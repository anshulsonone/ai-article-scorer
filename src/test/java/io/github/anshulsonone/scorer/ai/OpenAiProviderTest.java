package io.github.anshulsonone.scorer.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the real HTTP client against a local fake of the OpenAI API. */
class OpenAiProviderTest {

    private final ObjectMapper json = new ObjectMapper();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger failuresLeft = new AtomicInteger();
    private volatile String chatContent = "{}";
    private HttpServer server;
    private OpenAiProvider provider;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/", ex -> {
            JsonNode body = json.readTree(ex.getRequestBody());
            requests.add(body);
            String resp;
            int status = 200;
            if (failuresLeft.getAndDecrement() > 0) {
                status = 500;
                resp = "{}";
            } else if (ex.getRequestURI().getPath().endsWith("/embeddings")) {
                resp = "{\"model\":\"text-embedding-3-small\",\"data\":[{\"embedding\":[0.1,0.2,0.3]}],"
                        + "\"usage\":{\"prompt_tokens\":1000}}";
            } else {
                resp = json.writeValueAsString(json.createObjectNode()
                        .put("model", "gpt-4o-mini")
                        .set("choices", json.createArrayNode().add(json.createObjectNode()
                                .set("message", json.createObjectNode().put("content", chatContent)))))
                        .replaceFirst("\\}$", ",\"usage\":{\"prompt_tokens\":1000,\"completion_tokens\":100}}");
            }
            byte[] bytes = resp.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        provider = new OpenAiProvider("test-key", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "gpt-4o-mini", "text-embedding-3-small");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void embeddingReturnsTheVectorAndACostEstimate() {
        AiProvider.Embedding e = provider.embed("hello");
        assertThat(e.vector()).containsExactly(0.1, 0.2, 0.3);
        assertThat(e.costUsd()).isCloseTo(1000 * 0.02 / 1e6, org.assertj.core.api.Assertions.within(1e-12));
    }

    @Test
    void gradingUsesJsonModeAtLowTemperature() {
        chatContent = "{\"readability\":80,\"structure\":70,\"clarity\":75,\"grammar\":90,\"qualityScore\":79,\"feedback\":\"ok\"}";
        AiProvider.Quality q = provider.grade("T", "Body");
        assertThat(q.quality()).isEqualTo(79);
        assertThat(q.fallback()).isFalse();
        JsonNode req = requests.get(0);
        assertThat(req.path("response_format").path("type").asText()).isEqualTo("json_object");
        assertThat(req.path("temperature").asDouble()).isEqualTo(0.1);
    }

    @Test
    void aiWritingRunsAtHigherTemperatureForIndependentOpinions() {
        chatContent = "{\"aiScore\":42,\"reason\":\"x\"}";
        assertThat(provider.detectAiGenerated("T", "Body", 0).score()).isEqualTo(42);
        assertThat(requests.get(0).path("temperature").asDouble()).isEqualTo(0.7);
    }

    @Test
    void aTransientFailureIsRetriedOnce() {
        failuresLeft.set(1);
        chatContent = "{\"spamScore\":12}";
        assertThat(provider.classifySpam("T", "Body").score()).isEqualTo(12);
        assertThat(requests).hasSize(2);
    }

    @Test
    void invalidGradingJsonFailsOpenToNeutral() {
        chatContent = "{\"readability\":180}";
        AiProvider.Quality q = provider.grade("T", "Body");
        assertThat(q.fallback()).isTrue();
        assertThat(q.quality()).isEqualTo(50);
    }

    @Test
    void outOfRangeOrMissingJudgementsAreRejected() {
        assertThat(provider.parseJudgement("{\"aiScore\":140}", "aiScore", "m", 0)).isNull();
        assertThat(provider.parseJudgement("{\"other\":1}", "aiScore", "m", 0)).isNull();
        assertThat(provider.parseJudgement("not json", "aiScore", "m", 0)).isNull();
        assertThat(provider.parseJudgement("{\"aiScore\":\"high\"}", "aiScore", "m", 0)).isNull();
    }
}
