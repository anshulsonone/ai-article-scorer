package io.github.anshulsonone.scorer.pipeline;

import io.github.anshulsonone.scorer.ai.AiProvider;
import io.github.anshulsonone.scorer.ai.OfflineProvider;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The multi-signal scoring pipeline. Cheapest checks run first and can stop the pipeline before any paid call:
 * <ol>
 *   <li><b>Content hash</b>: identical text + title already scored means the embedding, quality and AI-writing
 *       results are reused (no model calls, $0).</li>
 *   <li><b>Own duplicate</b>: the author resubmitting the same text as one of their live articles.</li>
 *   <li><b>Embedding + originality</b>: cosine similarity against every earlier published article by other
 *       authors. Above the duplicate threshold, the pipeline stops. If no embedding can be computed, the article
 *       is <i>not</i> scored at all (an unchecked article must never pass as original), and a batch retries it.</li>
 *   <li><b>Quality</b>: LLM rubric (readability, structure, clarity, grammar). Fails open to a neutral 50.</li>
 *   <li><b>Spam</b>: LLM classifier, falling back to a heuristic.</li>
 *   <li><b>AI-writing</b>: N independent runs at higher temperature; the median is used, so one odd run can't
 *       swing the result.</li>
 *   <li><b>Combine + decide</b>: see {@link ScoreMath#combine}.</li>
 * </ol>
 */
public class ArticleScorer {

    /** Thrown when originality can't be computed; the caller leaves the article unscored for a later retry. */
    public static class OriginalityUnavailableException extends RuntimeException {
        public OriginalityUnavailableException(String message) {
            super(message);
        }
    }

    private record Cached(AiProvider.Embedding embedding, AiProvider.Quality quality, List<Double> aiRuns) {
    }

    private final AiProvider provider;
    private final CorpusStore corpus;
    private final ScoringConfig config;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public ArticleScorer(AiProvider provider, CorpusStore corpus, ScoringConfig config) {
        this.provider = provider;
        this.corpus = corpus;
        this.config = config;
    }

    public AiProvider provider() {
        return provider;
    }

    public ScoreResult score(Article article) {
        ScoreResult out = new ScoreResult();
        out.config = config;
        out.provider = provider.name();
        String text = article.text() == null ? "" : article.text().trim();
        String title = article.title() == null ? "" : article.title();

        // 1. content hash
        long t = System.nanoTime();
        out.contentHash = sha256(text + "\u0000" + title);
        Cached cached = cache.get(out.contentHash);
        out.cacheHit = cached != null;
        stage(out, "hash", "Content hash", cached != null ? "cached" : "ok", t,
                cached != null ? "Seen before: reusing embedding, quality and AI-writing results"
                        : "sha256 " + out.contentHash.substring(0, 12) + "…", 0);

        // 2. own duplicate
        t = System.nanoTime();
        Article own = corpus.findOwnWithSameText(article);
        if (own != null) {
            stage(out, "own", "Own-duplicate check", "stop", t, "Same text as your article \"" + own.title() + "\"", 0);
            out.closestMatch = new ScoreResult.Match(own.id(), own.title(), own.authorName(), 1.0);
            return duplicate(out, ScoreResult.Decision.OWN_DUPLICATE,
                    "This article has the same content as your article \"" + own.title() + "\"");
        }
        stage(out, "own", "Own-duplicate check", "ok", t, "No identical article by this author", 0);

        // 3. embedding
        t = System.nanoTime();
        AiProvider.Embedding embedding = cached != null ? cached.embedding() : provider.embed(text);
        if (embedding == null || embedding.vector() == null || embedding.vector().isEmpty()) {
            stage(out, "embed", "Embedding", "fail", t, "Embedding unavailable: article left unscored for retry", 0);
            throw new OriginalityUnavailableException("embedding unavailable for " + article.id());
        }
        addCost(out, cached != null ? 0 : embedding.costUsd(), "embedding_model", embedding.model());
        stage(out, "embed", "Embedding", cached != null ? "cached" : "ok", t,
                embedding.vector().size() + "-dim vector · " + embedding.model(), cached != null ? 0 : embedding.costUsd());

        // 4. originality
        t = System.nanoTime();
        CorpusStore.Nearest nearest = corpus.nearest(embedding.vector(), article);
        out.maxSimilarity = round3(nearest.similarity());
        if (nearest.article() != null) {
            out.closestMatch = new ScoreResult.Match(nearest.article().id(), nearest.article().title(),
                    nearest.article().authorName(), out.maxSimilarity);
        }
        out.originalityScore = round1(ScoreMath.originalityFromSimilarity(nearest.similarity(),
                config.originalityFloor(), config.duplicateThreshold()));
        if (nearest.similarity() > config.duplicateThreshold()) {
            stage(out, "orig", "Originality", "stop", t, String.format(Locale.ROOT,
                    "cosine %.3f > %.2f with \"%s\"", nearest.similarity(), config.duplicateThreshold(),
                    nearest.article().title()), 0);
            return duplicate(out, ScoreResult.Decision.DUPLICATE,
                    "This article is nearly identical to another author's article");
        }
        stage(out, "orig", "Originality", "ok", t, String.format(Locale.ROOT, "closest cosine %.3f → originality %.0f",
                nearest.similarity(), out.originalityScore), 0);

        // 5. quality
        t = System.nanoTime();
        AiProvider.Quality q = cached != null ? cached.quality() : provider.grade(title, text);
        out.qualityScore = q.quality();
        out.qualitySubScores.put("readability", q.readability());
        out.qualitySubScores.put("structure", q.structure());
        out.qualitySubScores.put("clarity", q.clarity());
        out.qualitySubScores.put("grammar", q.grammar());
        out.feedback = q.feedback();
        out.qualityFellBack = q.fallback();
        addCost(out, cached != null ? 0 : q.costUsd(), "chat_model", q.model());
        stage(out, "quality", "Quality rubric", cached != null ? "cached" : q.fallback() ? "fallback" : "ok", t,
                q.fallback() ? "Model unavailable: neutral 50 (fails open)" : String.format(Locale.ROOT,
                        "readability %.0f · structure %.0f · clarity %.0f · grammar %.0f",
                        q.readability(), q.structure(), q.clarity(), q.grammar()), cached != null ? 0 : q.costUsd());

        // 6. spam (never cached: cheap, and the classifier may improve)
        t = System.nanoTime();
        AiProvider.Judgement spam = provider.classifySpam(title, text);
        if (spam != null) {
            out.spamScore = spam.score();
            out.spamSource = provider.live() ? "model" : "heuristic";
            addCost(out, spam.costUsd(), "spam_model", spam.model());
        } else {
            out.spamScore = OfflineProvider.heuristicSpam(text);
            out.spamSource = "heuristic (model unavailable)";
        }
        stage(out, "spam", "Spam classifier", spam == null ? "fallback" : "ok", t,
                String.format(Locale.ROOT, "%.0f / 100 via %s", out.spamScore, out.spamSource),
                spam == null ? 0 : spam.costUsd());

        // 7. AI-writing, median of N
        t = System.nanoTime();
        List<Double> runs;
        double aiCost = 0;
        if (cached != null) {
            runs = cached.aiRuns();
        } else {
            runs = new ArrayList<>();
            for (int i = 0; i < Math.max(1, config.aiRuns()); i++) {
                AiProvider.Judgement j = provider.detectAiGenerated(title, text, i);
                if (j != null) {
                    runs.add(j.score());
                    aiCost += j.costUsd();
                    out.modelVersions.put("ai_generated_model", j.model());
                }
            }
            if (runs.isEmpty()) {
                stage(out, "ai", "AI-writing check", "fail", t, "Every run failed: article left unscored for retry", 0);
                throw new IllegalStateException("AI-generated check unavailable");
            }
        }
        out.estimatedCostUsd += aiCost;
        out.aiGeneratedRuns.addAll(runs);
        out.aiGeneratedScore = round1(ScoreMath.median(runs));
        stage(out, "ai", "AI-writing check", cached != null ? "cached" : "ok", t, String.format(Locale.ROOT,
                "%d runs %s → median %.0f", runs.size(), runs, out.aiGeneratedScore), aiCost);

        // 8. combine + decide
        t = System.nanoTime();
        ScoreMath.Combined c = ScoreMath.combine(out.qualityScore, out.originalityScore, out.spamScore,
                out.aiGeneratedScore, config.aiThreshold(), config.originalityLow(), config.reportBelow());
        out.aiGeneratedFlagged = c.aiFlagged();
        out.authenticityScore = c.authenticity() == null ? null : round1(c.authenticity());
        out.originalityUsed = round1(c.originalityUsed());
        out.submissionScore = round1(c.submission());
        out.hiddenFromReaders = c.hiddenFromReaders();
        out.sendsImprovementReport = c.submission() < config.reportBelow();
        if (c.submission() >= config.publishThreshold()) {
            out.decision = ScoreResult.Decision.APPROVED;
        } else {
            out.decision = ScoreResult.Decision.REJECTED;
            out.rejectionReason = String.format(Locale.ROOT,
                    "Score %.0f/100 is below the %.0f needed to publish.", c.submission(), config.publishThreshold())
                    + (out.feedback == null ? "" : " " + out.feedback);
        }
        stage(out, "decide", "Combine & decide", "ok", t, String.format(Locale.ROOT,
                "0.50×%.0f + 0.25×%.0f + 0.25×(100−%.0f) = %.1f → %s", out.qualityScore, c.originalityUsed(),
                out.spamScore, c.submission(), out.decision), 0);

        cache.put(out.contentHash, new Cached(embedding, q, List.copyOf(runs)));
        return out;
    }

    private ScoreResult duplicate(ScoreResult out, ScoreResult.Decision decision, String reason) {
        out.decision = decision;
        out.rejectionReason = reason;
        out.originalityScore = 0d;
        out.submissionScore = 0d;
        return out;
    }

    private static void stage(ScoreResult out, String key, String label, String status, long startedNanos,
                              String detail, double cost) {
        double ms = Math.round((System.nanoTime() - startedNanos) / 10_000.0) / 100.0;
        out.trace.add(new ScoreResult.Stage(key, label, status, ms, detail, cost));
    }

    private static void addCost(ScoreResult out, double cost, String key, String model) {
        out.estimatedCostUsd += cost;
        if (model != null) out.modelVersions.put(key, model);
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
