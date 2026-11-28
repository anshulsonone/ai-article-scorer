package io.github.anshulsonone.scorer.pipeline;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure scoring formulas, kept separate so they can be unit-tested exhaustively. */
public final class ScoreMath {

    private ScoreMath() {
    }

    public static final double W_QUALITY = 0.50, W_ORIGINALITY = 0.25, W_ANTI_SPAM = 0.25;

    /** Outcome of {@link #combine}. */
    public record Combined(boolean aiFlagged, Double authenticity, double originalityUsed, double submission,
                           boolean hiddenFromReaders) {
    }

    /**
     * Overall score = 0.50×quality + 0.25×originality + 0.25×(100−spam).
     * <p>
     * When the article is flagged as AI-generated <i>and</i> originality is low, originality is replaced by
     * "authenticity": the average of originality and the human-written score (100 − AI score). A polished but
     * original article is never penalised for sounding like AI; an AI rewrite of someone else's work is.
     * <p>
     * The score is hidden from readers only when that penalty applied, the result is under the report line, and the
     * combined originality is the weakest of the three parts, i.e. it is the main reason the score is low.
     */
    public static Combined combine(double quality, double originality, double spam, Double aiScore,
                                   double aiThreshold, double originalityLow, double reportBelow) {
        boolean aiFlagged = aiScore != null && aiScore > aiThreshold;
        Double authenticity = null;
        double originalityForScore = originality;
        if (aiFlagged && originality < originalityLow) {
            authenticity = (originality + (100d - aiScore)) / 2d;
            originalityForScore = authenticity;
        }
        double submission = clamp(W_QUALITY * quality + W_ORIGINALITY * originalityForScore + W_ANTI_SPAM * (100d - spam));
        boolean hidden = authenticity != null
                && submission < reportBelow
                && originalityForScore <= quality
                && originalityForScore <= (100d - spam);
        return new Combined(aiFlagged, authenticity, originalityForScore, submission, hidden);
    }

    /** 100 at or below the floor similarity, linear down to 0 at the duplicate threshold. */
    public static double originalityFromSimilarity(double maxSim, double floor, double duplicateThreshold) {
        if (maxSim <= floor) return 100d;
        double span = duplicateThreshold - floor;
        if (span <= 0d) return maxSim > duplicateThreshold ? 0d : 100d;
        return clamp((duplicateThreshold - maxSim) / span * 100d);
    }

    public static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2d;
    }

    /** Dot product over product of L2 norms; 0 for null, empty or mismatched vectors. */
    public static double cosine(List<Double> a, List<Double> b) {
        if (a == null || b == null || a.isEmpty() || a.size() != b.size()) return 0d;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.size(); i++) {
            double x = a.get(i), y = b.get(i);
            dot += x * y;
            na += x * x;
            nb += y * y;
        }
        return na == 0 || nb == 0 ? 0d : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    static double clamp(double v) {
        return Math.max(0d, Math.min(100d, v));
    }
}
