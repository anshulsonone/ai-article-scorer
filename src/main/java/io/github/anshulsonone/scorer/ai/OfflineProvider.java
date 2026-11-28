package io.github.anshulsonone.scorer.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, free stand-ins for the model calls so the pipeline runs without an API key.
 * <ul>
 *   <li><b>Embedding</b>: feature-hashed bag of unigrams + bigrams (sublinear TF, signed hashing, L2-normalised).
 *       Near-duplicates land above 0.9 cosine; unrelated text lands near 0.</li>
 *   <li><b>Quality</b>: Flesch reading ease, paragraphing, sentence-length targets and simple grammar checks,
 *       combined with the same weights the GPT rubric is asked to use.</li>
 *   <li><b>Spam</b>: caps ratio, link density, promo phrases and keyword stuffing.</li>
 *   <li><b>AI-writing</b>: stock-transition density, sentence-length uniformity and absence of first person or
 *       concrete detail. Each "run" adds deterministic jitter so the median-of-N logic is exercised.</li>
 * </ul>
 * These are heuristics, not models: good enough to demonstrate the pipeline's behaviour, not to judge real writing.
 */
public class OfflineProvider implements AiProvider {

    public static final String MODEL = "offline-heuristics-v1";
    static final int DIM = 512;

    private static final Pattern WORD = Pattern.compile("\\p{L}+(?:'\\p{L}+)?");
    private static final Set<String> STOP = Set.of("the", "a", "an", "and", "or", "but", "of", "to", "in", "on",
            "for", "with", "is", "are", "was", "were", "be", "it", "that", "this", "as", "at", "by", "from", "its",
            "has", "have", "had", "not", "they", "their", "you", "your", "can", "will", "so", "if", "than", "then");
    private static final List<String> STOCK_PHRASES = List.of("moreover", "furthermore", "in conclusion",
            "it is important to note", "it's important to note", "additionally", "in today's fast-paced world",
            "plays a crucial role", "plays a vital role", "delve", "a testament to", "navigate the complexities",
            "in summary", "overall,", "ever-evolving", "landscape", "unlock the potential", "harness the power",
            "it is worth noting", "on the other hand", "in the realm of", "seamless", "foster", "pivotal");
    private static final List<String> PROMO = List.of("buy now", "click here", "limited time", "discount", "act now",
            "guaranteed", "best price", "% off", "free shipping", "order today", "special offer", "sign up now",
            "100%", "don't miss");
    private static final Set<String> NO_APOSTROPHE = Set.of("dont", "cant", "wont", "doesnt", "isnt", "didnt",
            "im", "ive", "youre", "theyre", "wasnt", "arent", "couldnt", "shouldnt", "wouldnt");
    private static final Set<String> FIRST_PERSON = Set.of("i", "my", "me", "we", "our", "i'm", "i've", "us");

    @Override
    public String name() {
        return "Offline heuristics (no API key)";
    }

    @Override
    public boolean live() {
        return false;
    }

    // ---- embedding ----------------------------------------------------------------------------------------

    @Override
    public Embedding embed(String text) {
        List<String> words = contentWords(text);
        Map<Integer, Double> tf = new HashMap<>();
        for (int i = 0; i < words.size(); i++) {
            addFeature(tf, words.get(i), 1.0);
            if (i + 1 < words.size()) addFeature(tf, words.get(i) + "_" + words.get(i + 1), 0.5);
        }
        double[] v = new double[DIM];
        for (Map.Entry<Integer, Double> e : tf.entrySet()) {
            int signedIdx = e.getKey();
            int idx = Math.abs(signedIdx) % DIM;
            double w = 1 + Math.log(e.getValue());
            v[idx] += signedIdx < 0 ? -w : w;
        }
        double norm = 0;
        for (double d : v) norm += d * d;
        norm = Math.sqrt(norm);
        List<Double> out = new ArrayList<>(DIM);
        for (double d : v) out.add(norm == 0 ? 0 : d / norm);
        return new Embedding(out, MODEL, 0);
    }

    private static void addFeature(Map<Integer, Double> tf, String feature, double weight) {
        int h = feature.hashCode() * 0x9E3779B1;
        int key = (h & 1) == 0 ? (h >>> 1) + 1 : -((h >>> 1) + 1);
        tf.merge(key, weight, Double::sum);
    }

    // ---- quality ------------------------------------------------------------------------------------------

    @Override
    public Quality grade(String title, String text) {
        TextStats s = TextStats.of(text);
        if (s.words == 0) return Quality.neutral(MODEL);

        double fre = 206.835 - 1.015 * s.avgSentenceWords() - 84.6 * ((double) s.syllables / s.words);
        double readability = fre >= 60 ? 85 + (fre - 60) / 4 : 85 - (60 - fre) * 1.1;

        double avgPara = (double) s.words / s.paragraphs;
        double structure = 30 + Math.min(s.paragraphs, 4) * 15 + (avgPara >= 30 && avgPara <= 130 ? 10 : 0);
        if (avgPara > 140) structure -= Math.min(50, (avgPara - 140) / 3);
        if (avgPara < 20) structure -= 15;
        if (s.paragraphs == 1 && s.words > 100) structure -= 15; // one unbroken block

        double clarity = 100 - Math.abs(s.avgSentenceWords() - 17) * 3 - Math.min(30, s.longSentences * 4)
                - Math.max(0, s.topWordShare - 0.06) * 600; // keyword stuffing reads badly

        double grammar = 96 - s.lowercaseStarts * 6 - s.repeatedWords * 8 - s.lowercaseI * 4 - s.doublePunct * 3
                - s.missingApostrophes * 4 - Math.max(0, s.capsRatio - 0.25) * 200
                - (s.endsWithPunctuation ? 0 : 10);

        readability = clamp(readability);
        structure = clamp(structure);
        clarity = clamp(clarity);
        grammar = clamp(grammar);
        double quality = readability * 0.25 + structure * 0.20 + clarity * 0.30 + grammar * 0.25;
        return new Quality(round(readability), round(structure), round(clarity), round(grammar), round(quality),
                feedback(readability, structure, clarity, grammar, s), MODEL, 0, false);
    }

    private static String feedback(double r, double st, double c, double g, TextStats s) {
        double min = Math.min(Math.min(r, st), Math.min(c, g));
        if (min >= 80) return "Clear, well-structured writing. Nothing major to fix.";
        if (s.topWordShare > 0.1) return "The same keyword is repeated so often it reads as stuffing; write for people.";
        if (min == st) return s.paragraphs < 3
                ? "Break the text into shorter paragraphs, each with one main idea."
                : "Some paragraphs are very long; split them so each makes one point.";
        if (min == c) return String.format(Locale.ROOT,
                "Sentences average %.0f words; aim for 12–22 and split the longest ones.", s.avgSentenceWords());
        if (min == g) return "Check capitalisation at sentence starts, repeated words and missing punctuation.";
        return "Use shorter words and sentences to make the piece easier to read.";
    }

    // ---- spam ---------------------------------------------------------------------------------------------

    @Override
    public Judgement classifySpam(String title, String text) {
        return new Judgement(heuristicSpam(text), "heuristic", MODEL, 0);
    }

    /** Caps ratio, link density and $ count as in the production fallback, plus promo phrases and stuffing. */
    public static double heuristicSpam(String text) {
        if (text == null || text.isBlank()) return 0;
        int len = text.length(), uppers = 0, letters = 0, dollar = 0;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) uppers++;
            }
            if (c == '$') dollar++;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        double capsRatio = letters > 0 ? (double) uppers / letters : 0;
        double linksDensity = count(lower, "http") * 100.0 / Math.max(len, 200);
        double risk = 0;
        if (capsRatio > 0.35) risk += (capsRatio - 0.35) * 1.5;
        if (linksDensity > 0.5) risk += Math.min(0.4, linksDensity * 0.15);
        if (dollar >= 5) risk += 0.05;
        for (String p : PROMO) risk += Math.min(2, count(lower, p)) * 0.08;

        List<String> words = contentWords(text);
        if (words.size() >= 40) {
            Map<String, Integer> freq = new HashMap<>();
            words.forEach(w -> freq.merge(w, 1, Integer::sum));
            double top = freq.values().stream().mapToInt(i -> i).max().orElse(0) / (double) words.size();
            if (top > 0.06) risk += (top - 0.06) * 4;
        }
        return round(clamp(risk * 100));
    }

    // ---- AI-writing ---------------------------------------------------------------------------------------

    @Override
    public Judgement detectAiGenerated(String title, String text, int run) {
        TextStats s = TextStats.of(text);
        if (s.words == 0) return null;
        String lower = text.toLowerCase(Locale.ROOT);
        int stock = 0;
        for (String p : STOCK_PHRASES) stock += count(lower, p);
        double stockPer100 = stock * 100.0 / s.words;

        double score = 24 + Math.min(45, stockPer100 * 22);
        double cv = s.sentenceLengthCv();
        if (s.sentences >= 4 && cv < 0.40) score += (0.40 - cv) * 90; // rhythm needs a few sentences to judge
        double fp = s.firstPerson / (double) s.words;
        if (fp < 0.005) score += 12;
        else score -= Math.min(10, fp * 400);
        if (s.digits > 0) score -= 4;

        // Independent "opinions": deterministic jitter per run so repeated runs differ but tests stay stable.
        long seed = (text.hashCode() * 31L + run) * 0x9E3779B97F4A7C15L;
        double jitter = ((seed >>> 11) % 1800) / 100.0 - 9.0;
        return new Judgement(round(clamp(score + jitter)), String.format(Locale.ROOT,
                "%d stock phrases, sentence-length variation %.2f, first-person %.1f%%", stock, cv, fp * 100), MODEL, 0);
    }

    // ---- helpers ------------------------------------------------------------------------------------------

    static List<String> contentWords(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String w = m.group();
            if (w.length() > 1 && !STOP.contains(w)) out.add(w);
        }
        return out;
    }

    private static int count(String hay, String needle) {
        int n = 0, idx = 0;
        while ((idx = hay.indexOf(needle, idx)) != -1) {
            n++;
            idx += needle.length();
        }
        return n;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(100, v));
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** Surface statistics of plain text with blank-line paragraph breaks. */
    static final class TextStats {
        int words, sentences, paragraphs, syllables, longSentences, lowercaseStarts, repeatedWords, lowercaseI,
                doublePunct, firstPerson, digits, missingApostrophes;
        double capsRatio, topWordShare;
        boolean endsWithPunctuation;
        final List<Integer> sentenceLengths = new ArrayList<>();

        static TextStats of(String text) {
            TextStats s = new TextStats();
            if (text == null || text.isBlank()) return s;
            String t = text.trim();
            s.paragraphs = Math.max(1, t.split("\\n\\s*\\n").length);
            s.endsWithPunctuation = t.matches("(?s).*[.!?\"'”’)]$");
            s.doublePunct = (int) Pattern.compile("[!?.,]{2,}").matcher(t).results()
                    .filter(r -> !r.group().equals("...")).count();
            s.digits = (int) t.chars().filter(Character::isDigit).count();
            long letters = t.chars().filter(Character::isLetter).count();
            s.capsRatio = letters == 0 ? 0 : t.chars().filter(Character::isUpperCase).count() / (double) letters;
            List<String> content = contentWords(t);
            if (content.size() >= 30) {
                Map<String, Integer> freq = new HashMap<>();
                content.forEach(w -> freq.merge(w, 1, Integer::sum));
                s.topWordShare = freq.values().stream().mapToInt(i -> i).max().orElse(0) / (double) content.size();
            }
            for (String sentence : t.split("(?<=[.!?])\\s+")) {
                String sTrim = sentence.trim();
                if (sTrim.isEmpty()) continue;
                Matcher m = WORD.matcher(sTrim);
                int n = 0;
                String prev = null;
                while (m.find()) {
                    String w = m.group();
                    String lw = w.toLowerCase(Locale.ROOT);
                    n++;
                    s.syllables += syllables(lw);
                    if (FIRST_PERSON.contains(lw)) s.firstPerson++;
                    if (w.equals("i")) s.lowercaseI++;
                    if (NO_APOSTROPHE.contains(w)) s.missingApostrophes++;
                    if (lw.equals(prev) && lw.length() > 1) s.repeatedWords++;
                    prev = lw;
                }
                if (n == 0) continue;
                s.sentences++;
                s.words += n;
                s.sentenceLengths.add(n);
                if (n > 35) s.longSentences++;
                char first = sTrim.charAt(0);
                if (Character.isLetter(first) && Character.isLowerCase(first)) s.lowercaseStarts++;
            }
            return s;
        }

        double avgSentenceWords() {
            return sentences == 0 ? 0 : (double) words / sentences;
        }

        double sentenceLengthCv() {
            if (sentenceLengths.size() < 2) return 1;
            double mean = avgSentenceWords(), var = 0;
            for (int n : sentenceLengths) var += (n - mean) * (n - mean);
            return Math.sqrt(var / sentenceLengths.size()) / mean;
        }

        static int syllables(String w) {
            int count = 0;
            boolean prevVowel = false;
            for (int i = 0; i < w.length(); i++) {
                boolean v = "aeiouy".indexOf(w.charAt(i)) >= 0;
                if (v && !prevVowel) count++;
                prevVowel = v;
            }
            if (w.endsWith("e") && count > 1 && !w.endsWith("le")) count--;
            return Math.max(1, count);
        }
    }
}
