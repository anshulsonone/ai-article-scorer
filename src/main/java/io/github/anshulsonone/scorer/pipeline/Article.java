package io.github.anshulsonone.scorer.pipeline;

import java.time.Instant;
import java.util.Locale;

/**
 * An article to score or a published article in the corpus. {@code text} is plain text with blank lines between
 * paragraphs.
 */
public record Article(String id, String title, String authorId, String authorName, Instant publishedOn, String text) {

    /** Visible words only, ignoring case and punctuation: what "the same content" is compared on. */
    public String comparableText() {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }
}
