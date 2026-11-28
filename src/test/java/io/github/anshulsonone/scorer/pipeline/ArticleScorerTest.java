package io.github.anshulsonone.scorer.pipeline;

import io.github.anshulsonone.scorer.ai.AiProvider;
import io.github.anshulsonone.scorer.ai.OfflineProvider;
import io.github.anshulsonone.scorer.demo.Samples;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArticleScorerTest {

    private CorpusStore corpus;
    private ArticleScorer scorer;

    @BeforeEach
    void setUp() {
        OfflineProvider provider = new OfflineProvider();
        corpus = new CorpusStore();
        Samples.corpus().forEach(a -> corpus.publish(a, provider));
        scorer = new ArticleScorer(provider, corpus, ScoringConfig.defaults());
    }

    private ScoreResult score(String sampleId) {
        Samples.Sample s = Samples.samples().stream().filter(x -> x.id().equals(sampleId)).findFirst().orElseThrow();
        return scorer.score(new Article("sub", s.title(), s.authorId(), s.authorName(), Samples.NOW, s.text()));
    }

    @Test
    void personalEssayIsApprovedAndReadsAsHuman() {
        ScoreResult r = score("human");
        assertThat(r.decision).isEqualTo(ScoreResult.Decision.APPROVED);
        assertThat(r.aiGeneratedFlagged).isFalse();
        assertThat(r.sendsImprovementReport).isFalse();
    }

    @Test
    void originalButAiSoundingTextIsFlaggedYetNotPenalised() {
        ScoreResult r = score("ai-filler");
        assertThat(r.aiGeneratedFlagged).isTrue();
        assertThat(r.authenticityScore).isNull();
        assertThat(r.decision).isEqualTo(ScoreResult.Decision.APPROVED);
    }

    @Test
    void aiRewriteOfAnotherAuthorsArticleGetsTheAuthenticityPenalty() {
        ScoreResult r = score("ai-rewrite");
        assertThat(r.closestMatch.articleId()).isEqualTo("a-sourdough");
        assertThat(r.originalityScore).isLessThan(50);
        assertThat(r.aiGeneratedFlagged).isTrue();
        assertThat(r.authenticityScore).isNotNull().isLessThan(r.originalityScore);
    }

    @Test
    void spamIsRejected() {
        ScoreResult r = score("spam");
        assertThat(r.decision).isEqualTo(ScoreResult.Decision.REJECTED);
        assertThat(r.spamScore).isGreaterThan(80);
        assertThat(r.rejectionReason).contains("below the 50 needed");
    }

    @Test
    void wallOfTextPassesButTriggersAnImprovementReport() {
        ScoreResult r = score("wall");
        assertThat(r.decision).isEqualTo(ScoreResult.Decision.APPROVED);
        assertThat(r.sendsImprovementReport).isTrue();
        assertThat(r.aiGeneratedFlagged).isFalse();
    }

    @Test
    void nearDuplicateStopsAtOriginalityBeforeAnyQualityCall() {
        ScoreResult r = score("near-dup");
        assertThat(r.decision).isEqualTo(ScoreResult.Decision.DUPLICATE);
        assertThat(r.maxSimilarity).isGreaterThan(0.92);
        assertThat(r.qualityScore).isNull();
        assertThat(r.trace).extracting(ScoreResult.Stage::key).doesNotContain("quality", "spam", "ai");
    }

    @Test
    void resubmittingYourOwnArticleIsAnOwnDuplicateNotPlagiarism() {
        ScoreResult r = score("own-dup");
        assertThat(r.decision).isEqualTo(ScoreResult.Decision.OWN_DUPLICATE);
        assertThat(r.closestMatch.articleId()).isEqualTo("a-notebook");
        assertThat(r.trace).extracting(ScoreResult.Stage::key).doesNotContain("embed");
    }

    @Test
    void yourOwnEarlierArticleDoesNotLowerYourOriginality() {
        Samples.Sample s = Samples.samples().stream().filter(x -> x.id().equals("near-dup")).findFirst().orElseThrow();
        ScoreResult r = scorer.score(new Article("sub", s.title(), "u-priya", "Priya Raman", Samples.NOW, s.text()));
        assertThat(r.decision).isNotEqualTo(ScoreResult.Decision.DUPLICATE);
    }

    @Test
    void aSourcePublishedAfterTheSubmissionIsIgnored() {
        Samples.Sample s = Samples.samples().stream().filter(x -> x.id().equals("near-dup")).findFirst().orElseThrow();
        Instant beforeEverything = Samples.NOW.minusSeconds(365L * 24 * 3600);
        ScoreResult r = scorer.score(new Article("sub", s.title(), "u-you", "You", beforeEverything, s.text()));
        assertThat(r.decision).isNotEqualTo(ScoreResult.Decision.DUPLICATE);
    }

    @Test
    void identicalResubmissionReusesCachedModelResults() {
        CountingProvider counting = new CountingProvider(new OfflineProvider());
        ArticleScorer s = new ArticleScorer(counting, corpus, ScoringConfig.defaults());
        Article a = new Article("x", "T", "u-you", "You", Samples.NOW, "Some fresh text about kites. It is mine.");
        ScoreResult first = s.score(a);
        int callsAfterFirst = counting.expensiveCalls.get();
        ScoreResult second = s.score(a);

        assertThat(first.cacheHit).isFalse();
        assertThat(second.cacheHit).isTrue();
        assertThat(counting.expensiveCalls.get()).isEqualTo(callsAfterFirst);
        assertThat(second.submissionScore).isEqualTo(first.submissionScore);
        assertThat(second.aiGeneratedRuns).isEqualTo(first.aiGeneratedRuns);
    }

    @Test
    void noEmbeddingMeansNoScoreAtAllRatherThanAFreePass() {
        AiProvider broken = new DelegatingProvider(new OfflineProvider()) {
            @Override
            public Embedding embed(String text) {
                return null;
            }
        };
        ArticleScorer s = new ArticleScorer(broken, corpus, ScoringConfig.defaults());
        assertThatThrownBy(() -> s.score(new Article("x", "T", "u-you", "You", Samples.NOW, "Hello there world.")))
                .isInstanceOf(ArticleScorer.OriginalityUnavailableException.class);
    }

    @Test
    void qualityFailsOpenToNeutralAndSpamFallsBackToTheHeuristic() {
        AiProvider flaky = new DelegatingProvider(new OfflineProvider()) {
            @Override
            public Quality grade(String title, String text) {
                return Quality.neutral("gpt");
            }

            @Override
            public Judgement classifySpam(String title, String text) {
                return null;
            }
        };
        ScoreResult r = new ArticleScorer(flaky, corpus, ScoringConfig.defaults())
                .score(new Article("x", "T", "u-you", "You", Samples.NOW, "CLICK HERE buy now discount act now!!"));
        assertThat(r.qualityFellBack).isTrue();
        assertThat(r.qualityScore).isEqualTo(50);
        assertThat(r.spamSource).startsWith("heuristic");
        assertThat(r.spamScore).isGreaterThan(0);
    }

    @Test
    void everyAiWritingRunFailingLeavesTheArticleUnscored() {
        AiProvider noAi = new DelegatingProvider(new OfflineProvider()) {
            @Override
            public Judgement detectAiGenerated(String title, String text, int run) {
                return null;
            }
        };
        ArticleScorer s = new ArticleScorer(noAi, corpus, ScoringConfig.defaults());
        assertThatThrownBy(() -> s.score(new Article("x", "T", "u-you", "You", Samples.NOW, "Words of mine here.")))
                .isInstanceOf(IllegalStateException.class);
    }

    // ---- test doubles ----------------------------------------------------------------------------------

    static class DelegatingProvider implements AiProvider {
        final AiProvider d;

        DelegatingProvider(AiProvider d) {
            this.d = d;
        }

        public String name() { return "test"; }
        public boolean live() { return false; }
        public Embedding embed(String text) { return d.embed(text); }
        public Quality grade(String title, String text) { return d.grade(title, text); }
        public Judgement classifySpam(String title, String text) { return d.classifySpam(title, text); }
        public Judgement detectAiGenerated(String title, String text, int run) { return d.detectAiGenerated(title, text, run); }
    }

    static class CountingProvider extends DelegatingProvider {
        final AtomicInteger expensiveCalls = new AtomicInteger();

        CountingProvider(AiProvider d) {
            super(d);
        }

        @Override
        public Embedding embed(String text) {
            expensiveCalls.incrementAndGet();
            return super.embed(text);
        }

        @Override
        public Quality grade(String title, String text) {
            expensiveCalls.incrementAndGet();
            return super.grade(title, text);
        }

        @Override
        public Judgement detectAiGenerated(String title, String text, int run) {
            expensiveCalls.incrementAndGet();
            return super.detectAiGenerated(title, text, run);
        }
    }
}
