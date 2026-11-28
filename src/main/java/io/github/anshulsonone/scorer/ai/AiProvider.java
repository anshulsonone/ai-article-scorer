package io.github.anshulsonone.scorer.ai;

import java.util.List;

/**
 * The model calls the scoring pipeline makes. Two implementations:
 * {@link OpenAiProvider} (real embeddings + GPT judgements) and {@link OfflineProvider} (deterministic heuristics,
 * so the project runs and tests with no API key).
 */
public interface AiProvider {

    String name();

    boolean live();

    /** Embedding of the article text, or null when unavailable (the pipeline then refuses to score). */
    Embedding embed(String text);

    /** Editorial quality rubric. Never null: a failed call returns the neutral fallback. */
    Quality grade(String title, String text);

    /** 0 (not spam) – 100 (definite spam), or null when unavailable (the pipeline falls back to a heuristic). */
    Judgement classifySpam(String title, String text);

    /** One independent "was this written by an AI?" opinion, 0 (human) – 100 (AI), or null on failure. */
    Judgement detectAiGenerated(String title, String text, int run);

    record Embedding(List<Double> vector, String model, double costUsd) {
    }

    record Quality(double readability, double structure, double clarity, double grammar, double quality,
                   String feedback, String model, double costUsd, boolean fallback) {

        public static Quality neutral(String model) {
            return new Quality(50, 50, 50, 50, 50, null, model, 0, true);
        }
    }

    record Judgement(double score, String reason, String model, double costUsd) {
    }
}
