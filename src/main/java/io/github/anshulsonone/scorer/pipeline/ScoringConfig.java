package io.github.anshulsonone.scorer.pipeline;

/**
 * Pipeline thresholds (production defaults).
 *
 * @param publishThreshold    submission score needed to be approved
 * @param duplicateThreshold  embedding cosine above which an article is a near-duplicate of another author's
 * @param originalityFloor    cosine at or below which originality is a full 100
 * @param aiThreshold         AI-writing score above which the article is flagged (0–100)
 * @param aiRuns              independent AI-writing judgements per article; the median is used
 * @param originalityLow      originality below this triggers the authenticity penalty when AI-flagged
 * @param reportBelow         articles under this get an improvement report sent to the author
 */
public record ScoringConfig(double publishThreshold, double duplicateThreshold, double originalityFloor,
                            double aiThreshold, int aiRuns, double originalityLow, double reportBelow) {

    public static ScoringConfig defaults() {
        return new ScoringConfig(50, 0.92, 0.70, 50, 3, 50, 65);
    }
}
