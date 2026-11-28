package io.github.anshulsonone.scorer.demo;

import io.github.anshulsonone.scorer.pipeline.Article;
import io.github.anshulsonone.scorer.pipeline.ArticleScorer;
import io.github.anshulsonone.scorer.pipeline.CorpusStore;
import io.github.anshulsonone.scorer.pipeline.ScoreResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ScoreController {

    private static final int MAX_CHARS = 30_000;

    private final ArticleScorer scorer;
    private final CorpusStore corpus;

    public ScoreController(ArticleScorer scorer, CorpusStore corpus) {
        this.scorer = scorer;
        this.corpus = corpus;
    }

    public record ScoreRequest(String title, String authorId, String authorName, String text) {
    }

    @PostMapping("/score")
    public ResponseEntity<?> score(@RequestBody ScoreRequest req) {
        String text = req.text() == null ? "" : req.text();
        if (text.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Write something to score first."));
        }
        if (text.length() > MAX_CHARS) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("error", "Article is too long for the demo."));
        }
        Article a = new Article("submission", req.title(), blankTo(req.authorId(), "u-you"),
                blankTo(req.authorName(), "You"), Samples.NOW, text);
        try {
            return ResponseEntity.ok(scorer.score(a));
        } catch (ArticleScorer.OriginalityUnavailableException | IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error",
                    "A model call failed, so the article was left unscored (it would be retried by the next batch): "
                            + e.getMessage()));
        }
    }

    @GetMapping("/samples")
    public List<Samples.Sample> samples() {
        return Samples.samples();
    }

    @GetMapping("/corpus")
    public List<Article> corpus() {
        return corpus.all().stream().map(CorpusStore.Entry::article)
                .sorted(Comparator.comparing(Article::publishedOn)).toList();
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        return Map.of("provider", scorer.provider().name(), "live", scorer.provider().live());
    }

    private static String blankTo(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }
}
