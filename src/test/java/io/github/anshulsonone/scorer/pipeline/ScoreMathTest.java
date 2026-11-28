package io.github.anshulsonone.scorer.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class ScoreMathTest {

    private static ScoreMath.Combined combine(double q, double o, double spam, Double ai) {
        return ScoreMath.combine(q, o, spam, ai, 50, 50, 65);
    }

    @Test
    void weightsAreHalfQualityQuarterOriginalityQuarterAntiSpam() {
        assertThat(combine(80, 60, 20, null).submission()).isCloseTo(0.5 * 80 + 0.25 * 60 + 0.25 * 80, within(1e-9));
    }

    @Test
    void anAiFlagAloneDoesNotPenaliseOriginalWork() {
        ScoreMath.Combined c = combine(80, 90, 0, 95.0);
        assertThat(c.aiFlagged()).isTrue();
        assertThat(c.authenticity()).isNull();
        assertThat(c.submission()).isCloseTo(87.5, within(1e-9));
    }

    @Test
    void aiFlaggedAndLowOriginalityReplacesOriginalityWithAuthenticity() {
        ScoreMath.Combined c = combine(70, 40, 0, 80.0);
        assertThat(c.authenticity()).isCloseTo((40 + 20) / 2.0, within(1e-9));
        assertThat(c.originalityUsed()).isCloseTo(30, within(1e-9));
        assertThat(c.submission()).isCloseTo(0.5 * 70 + 0.25 * 30 + 25, within(1e-9));
    }

    @Test
    void hiddenFromReadersOnlyWhenThePenaltyIsTheMainReasonTheScoreIsLow() {
        // penalty applied, under report line, and authenticity is the weakest part
        assertThat(combine(40, 10, 40, 90.0).hiddenFromReaders()).isTrue();
        // penalty applied but score above the report line
        assertThat(combine(90, 40, 0, 60.0).hiddenFromReaders()).isFalse();
        // under the line but quality, not authenticity, is the weakest part
        assertThat(combine(5, 45, 0, 55.0).hiddenFromReaders()).isFalse();
        // no penalty at all
        assertThat(combine(20, 90, 60, 10.0).hiddenFromReaders()).isFalse();
    }

    @Test
    void submissionIsClampedToZeroToHundred() {
        assertThat(combine(100, 100, 0, null).submission()).isEqualTo(100);
        assertThat(combine(0, 0, 100, null).submission()).isEqualTo(0);
    }

    @ParameterizedTest
    @CsvSource({"0.10,100", "0.70,100", "0.81,50", "0.92,0", "0.99,0"})
    void originalityIsLinearBetweenTheFloorAndTheDuplicateThreshold(double sim, double expected) {
        assertThat(ScoreMath.originalityFromSimilarity(sim, 0.70, 0.92)).isCloseTo(expected, within(1e-6));
    }

    @Test
    void medianResistsOneOutlierRun() {
        assertThat(ScoreMath.median(List.of(20.0, 95.0, 24.0))).isEqualTo(24.0);
        assertThat(ScoreMath.median(List.of(10.0, 30.0))).isEqualTo(20.0);
    }

    @Test
    void cosineHandlesEdgeCases() {
        assertThat(ScoreMath.cosine(List.of(1.0, 0.0), List.of(1.0, 0.0))).isEqualTo(1.0);
        assertThat(ScoreMath.cosine(List.of(1.0, 0.0), List.of(0.0, 1.0))).isEqualTo(0.0);
        assertThat(ScoreMath.cosine(List.of(1.0), List.of(1.0, 2.0))).isEqualTo(0.0);
        assertThat(ScoreMath.cosine(List.of(0.0, 0.0), List.of(1.0, 2.0))).isEqualTo(0.0);
    }
}
