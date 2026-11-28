package io.github.anshulsonone.scorer.pipeline;

import io.github.anshulsonone.scorer.ai.AiProvider;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Published articles and their embeddings. In production this is a paged scan over the article collection; here it
 * is an in-memory map.
 */
public class CorpusStore {

    public record Entry(Article article, List<Double> embedding) {
    }

    public record Nearest(Article article, double similarity) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public void publish(Article article, AiProvider provider) {
        AiProvider.Embedding e = provider.embed(article.text());
        entries.put(article.id(), new Entry(article, e == null ? List.of() : e.vector()));
    }

    public Collection<Entry> all() {
        return entries.values();
    }

    /**
     * Most similar earlier article by another author. Reworking your own article isn't a copy, and an article
     * published after this one is skipped so a later copy can't make the original look like the duplicate.
     */
    public Nearest nearest(List<Double> embedding, Article submission) {
        Article best = null;
        double max = 0;
        for (Entry e : entries.values()) {
            Article a = e.article();
            if (a.id().equals(submission.id())
                    || (submission.authorId() != null && submission.authorId().equals(a.authorId()))
                    || (submission.publishedOn() != null && a.publishedOn() != null
                    && a.publishedOn().isAfter(submission.publishedOn()))) {
                continue;
            }
            double sim = ScoreMath.cosine(embedding, e.embedding());
            if (sim > max) {
                max = sim;
                best = a;
            }
        }
        return new Nearest(best, max);
    }

    /** The author's own published article with exactly the same visible words, or null. */
    public Article findOwnWithSameText(Article submission) {
        String text = submission.comparableText();
        if (submission.authorId() == null || text.isEmpty()) return null;
        for (Entry e : entries.values()) {
            Article a = e.article();
            if (!a.id().equals(submission.id()) && submission.authorId().equals(a.authorId())
                    && text.equals(a.comparableText())) {
                return a;
            }
        }
        return null;
    }
}
