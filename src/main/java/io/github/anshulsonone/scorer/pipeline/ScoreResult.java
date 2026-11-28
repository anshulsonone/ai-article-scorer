package io.github.anshulsonone.scorer.pipeline;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything the pipeline decided about one article, plus a trace of how it got there. */
public class ScoreResult {

    public enum Decision { APPROVED, REJECTED, DUPLICATE, OWN_DUPLICATE }

    /** One pipeline step, for the trace shown in the demo. */
    public record Stage(String key, String label, String status, double ms, String detail, double costUsd) {
    }

    public record Match(String articleId, String title, String authorName, Double similarity) {
    }

    public Decision decision;
    public String rejectionReason;
    public String contentHash;
    public boolean cacheHit;

    public Double submissionScore;
    public Double qualityScore;
    public final Map<String, Double> qualitySubScores = new LinkedHashMap<>();
    public String feedback;
    public boolean qualityFellBack;

    public Double originalityScore;
    public Double maxSimilarity;
    public Match closestMatch;

    public Double spamScore;
    public String spamSource;

    public Double aiGeneratedScore;
    public final List<Double> aiGeneratedRuns = new ArrayList<>();
    public boolean aiGeneratedFlagged;
    public Double authenticityScore;
    public Double originalityUsed;
    public boolean hiddenFromReaders;
    public boolean sendsImprovementReport;

    public double estimatedCostUsd;
    public String provider;
    public final Map<String, String> modelVersions = new LinkedHashMap<>();
    public final List<Stage> trace = new ArrayList<>();
    public ScoringConfig config;
}
