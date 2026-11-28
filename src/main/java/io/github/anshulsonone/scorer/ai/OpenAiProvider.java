package io.github.anshulsonone.scorer.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Real model calls against the OpenAI REST API using only the JDK HTTP client.
 * <ul>
 *   <li>JSON-mode responses, validated before use, retried once on transport or parse failure.</li>
 *   <li>Grading runs at temperature 0.1 for repeatability; the AI-writing check runs at 0.7 on purpose, because the
 *       pipeline takes the median of several runs and that only helps if the runs are independent opinions.</li>
 *   <li>Every call reports an estimated cost from token usage, so the pipeline can show what a score cost.</li>
 * </ul>
 */
public class OpenAiProvider implements AiProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiProvider.class);

    static final String QUALITY_SYSTEM_PROMPT =
            "You are an editorial quality assessor for a publishing platform. "
                    + "Evaluate the article on four dimensions: readability (0-100), structure (0-100), "
                    + "clarity (0-100), grammar (0-100). Also compute qualityScore as a weighted average: "
                    + "readability*0.25 + structure*0.20 + clarity*0.30 + grammar*0.25. "
                    + "Return ONLY valid JSON with keys readability, structure, clarity, grammar, qualityScore, feedback. "
                    + "Do not add commentary outside JSON.";

    static final String SPAM_SYSTEM_PROMPT =
            "You are a spam classifier. Analyze this article and score it from 0 (not spam) to 100 (definite spam). "
                    + "Consider: keyword stuffing, promotional content, AI-generated filler, repetitive sentences, "
                    + "misleading claims, gibberish. Return ONLY JSON: {\"spamScore\": 12, \"reason\": \"brief reason\"}";

    static final String AI_GENERATED_SYSTEM_PROMPT =
            "You estimate how likely an article was written by an AI language model rather than by a person. "
                    + "Score from 0 (clearly human-written) to 100 (clearly AI-generated). "
                    + "Signs of AI writing: generic, evenly paced sentences; stock transitions such as 'Moreover', "
                    + "'In conclusion', 'It is important to note'; even-handed hedging on every point; no personal "
                    + "specifics, lived experience or concrete detail; uniform paragraph shapes; summaries that restate "
                    + "the introduction. Signs of human writing: specific personal details, a distinctive voice, "
                    + "uneven rhythm, concrete examples, firm opinions, small imperfections. "
                    + "Clean, polished writing on its own is NOT evidence of AI. "
                    + "Return ONLY JSON: {\"aiScore\": 23, \"reason\": \"brief reason\"}";

    static final int QUALITY_CHAR_LIMIT = 16_000;
    static final int EMBEDDING_CHAR_LIMIT = 12_000;
    private static final int MAX_ATTEMPTS = 2;
    private static final double AI_GENERATED_TEMPERATURE = 0.7;

    // USD per 1M tokens (gpt-4o-mini input/output, text-embedding-3-small).
    private static final double CHAT_IN = 0.15, CHAT_OUT = 0.60, EMBED_IN = 0.02;

    private final String apiKey;
    private final String baseUrl;
    private final String chatModel;
    private final String embeddingModel;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();

    public OpenAiProvider(String apiKey, String baseUrl, String chatModel, String embeddingModel) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.chatModel = chatModel;
        this.embeddingModel = embeddingModel;
    }

    @Override
    public String name() {
        return "OpenAI · " + chatModel + " + " + embeddingModel;
    }

    @Override
    public boolean live() {
        return true;
    }

    @Override
    public Embedding embed(String text) {
        String input = clip(text, EMBEDDING_CHAR_LIMIT);
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                JsonNode resp = post("/embeddings", Map.of("model", embeddingModel, "input", input));
                List<Double> v = new ArrayList<>();
                resp.path("data").path(0).path("embedding").forEach(n -> v.add(n.asDouble()));
                if (!v.isEmpty()) {
                    double cost = resp.path("usage").path("prompt_tokens").asDouble() * EMBED_IN / 1e6;
                    return new Embedding(v, resp.path("model").asText(embeddingModel), cost);
                }
            } catch (Exception e) {
                log.warn("embedding attempt {} failed: {}", attempt + 1, e.getMessage());
            }
        }
        return null;
    }

    @Override
    public Quality grade(String title, String text) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                Chat chat = chat(QUALITY_SYSTEM_PROMPT, userContent(title, text), 200, 0.1);
                Quality q = parseQuality(chat.content, chat.model, chat.cost);
                if (q != null) return q;
            } catch (Exception e) {
                log.warn("quality attempt {} failed: {}", attempt + 1, e.getMessage());
            }
        }
        return Quality.neutral(chatModel);
    }

    @Override
    public Judgement classifySpam(String title, String text) {
        return judgement(SPAM_SYSTEM_PROMPT, "spamScore", title, text, 0.1);
    }

    @Override
    public Judgement detectAiGenerated(String title, String text, int run) {
        return judgement(AI_GENERATED_SYSTEM_PROMPT, "aiScore", title, text, AI_GENERATED_TEMPERATURE);
    }

    private Judgement judgement(String system, String key, String title, String text, double temperature) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            try {
                Chat chat = chat(system, userContent(title, text), 120, temperature);
                Judgement j = parseJudgement(chat.content, key, chat.model, chat.cost);
                if (j != null) return j;
            } catch (Exception e) {
                log.warn("{} attempt {} failed: {}", key, attempt + 1, e.getMessage());
            }
        }
        return null;
    }

    // ---- parsing (package-private for tests) --------------------------------------------------------------

    Quality parseQuality(String content, String model, double cost) {
        try {
            JsonNode n = json.readTree(content);
            double r = n.path("readability").asDouble(-1), s = n.path("structure").asDouble(-1);
            double c = n.path("clarity").asDouble(-1), g = n.path("grammar").asDouble(-1);
            double q = n.path("qualityScore").asDouble(-1);
            for (double d : new double[]{r, s, c, g, q}) {
                if (d < 0 || d > 100) return null;
            }
            String feedback = n.hasNonNull("feedback") ? n.get("feedback").asText() : null;
            return new Quality(r, s, c, g, q, feedback, model, cost, false);
        } catch (Exception e) {
            return null;
        }
    }

    Judgement parseJudgement(String content, String key, String model, double cost) {
        try {
            JsonNode n = json.readTree(content);
            if (!n.has(key) || !n.get(key).isNumber()) return null;
            double v = n.get(key).asDouble();
            if (v < 0 || v > 100) return null;
            return new Judgement(v, n.path("reason").asText(null), model, cost);
        } catch (Exception e) {
            return null;
        }
    }

    // ---- transport ----------------------------------------------------------------------------------------

    private record Chat(String content, String model, double cost) {
    }

    private Chat chat(String system, String user, int maxTokens, double temperature) throws Exception {
        JsonNode resp = post("/chat/completions", Map.of(
                "model", chatModel,
                "temperature", temperature,
                "max_tokens", maxTokens,
                "response_format", Map.of("type", "json_object"),
                "messages", List.of(Map.of("role", "system", "content", system),
                        Map.of("role", "user", "content", user))));
        String content = resp.path("choices").path(0).path("message").path("content").asText("");
        double cost = resp.path("usage").path("prompt_tokens").asDouble() * CHAT_IN / 1e6
                + resp.path("usage").path("completion_tokens").asDouble() * CHAT_OUT / 1e6;
        return new Chat(content, resp.path("model").asText(chatModel), cost);
    }

    private JsonNode post(String path, Map<String, Object> body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(45))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() / 100 != 2) {
            throw new IllegalStateException("HTTP " + res.statusCode());
        }
        return json.readTree(res.body());
    }

    private static String userContent(String title, String text) {
        return "Title: " + (title == null ? "" : title) + "\n\nArticle:\n" + clip(text, QUALITY_CHAR_LIMIT);
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() > max ? s.substring(0, max) : s;
    }
}
