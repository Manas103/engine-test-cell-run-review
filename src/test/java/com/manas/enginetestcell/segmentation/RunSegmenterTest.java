package com.manas.enginetestcell.segmentation;

import com.manas.enginetestcell.generator.SyntheticRunGenerator;
import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.model.ChannelSample;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RunSegmenterTest {

    private static ChannelSample sample(int sequence, double value) {
        return new ChannelSample("RUN", ChannelId.N1_PCT, sequence, Instant.EPOCH.plusSeconds(sequence), value);
    }

    @Test
    void everySampleBelongsToExactlyOneContiguousNonOverlappingSegment() {
        List<ChannelSample> timeline = new ArrayList<>();
        double v = 20.0;
        for (int i = 0; i < 240; i++) {
            v += (i % 7 == 0) ? 4.0 : 0.1; // occasional bigger jumps mixed with small noise
            timeline.add(sample(i, v));
        }
        RunSegmenter segmenter = new RunSegmenter(1.5, 5);
        List<Segment> segments = segmenter.segment(timeline);

        assertThat(segments).isNotEmpty();
        int coveredCount = 0;
        int expectedNextStart = 0;
        for (Segment s : segments) {
            assertThat(s.startSequence()).isEqualTo(expectedNextStart);
            assertThat(s.endSequence()).isGreaterThanOrEqualTo(s.startSequence());
            coveredCount += s.sampleCount();
            expectedNextStart = s.endSequence() + 1;
        }
        assertThat(coveredCount).isEqualTo(timeline.size());
        assertThat(expectedNextStart).isEqualTo(240);
    }

    @Test
    void handCraftedHoldRampHoldProfileSegmentsCorrectly() {
        List<ChannelSample> timeline = new ArrayList<>();
        int seq = 0;
        // Held phase: 20 samples near 20.0 (tiny jitter under threshold).
        for (int i = 0; i < 20; i++) {
            timeline.add(sample(seq++, 20.0 + (i % 2 == 0 ? 0.05 : -0.05)));
        }
        // Ramp: 10 samples, 3.0 step each (over threshold).
        double v = 20.0;
        for (int i = 0; i < 10; i++) {
            v += 3.0;
            timeline.add(sample(seq++, v));
        }
        // Held phase: 20 samples near 50.0.
        for (int i = 0; i < 20; i++) {
            timeline.add(sample(seq++, 50.0 + (i % 2 == 0 ? 0.05 : -0.05)));
        }

        RunSegmenter segmenter = new RunSegmenter(1.0, 5);
        List<Segment> segments = segmenter.segment(timeline);

        assertThat(segments.get(0).type()).isEqualTo(SegmentType.STEADY_STATE);
        assertThat(segments.get(0).startSequence()).isEqualTo(0);

        assertThat(segments.get(segments.size() - 1).type()).isEqualTo(SegmentType.STEADY_STATE);
        assertThat(segments.get(segments.size() - 1).endSequence()).isEqualTo(49);

        boolean anyTransient = segments.stream().anyMatch(s -> s.type() == SegmentType.TRANSIENT);
        assertThat(anyTransient).isTrue();
    }

    /**
     * With the generator's own scripted profile (idle / ramp / cruise1 /
     * ramp / cruise2 / ramp / idle, 7 phases), a step threshold of 1.5
     * (the natural first guess, since the spool-up ramp's per-sample step
     * is 3.0) turned out to be too coarse: the throttle-change ramp
     * between cruise1 and cruise2 is shallower (1.33 per sample, since it
     * covers a smaller N1 range over the same 15 samples) and mostly fell
     * under a 1.5 threshold, so that ramp was folded into one large
     * merged steady-state segment spanning both cruise phases, silently
     * losing the throttle-change transient. The measurement that
     * discriminated: printing the actual segment boundaries showed 5
     * segments instead of the expected 7, with segment 3 spanning
     * [45, 179] instead of stopping at 104. The fix is not in
     * {@link RunSegmenter} itself (a single global threshold is the
     * documented, deliberate tradeoff; see its class javadoc) but in
     * choosing a threshold that actually separates this run's shallowest
     * ramp from its noisiest hold: 0.9 sits below the throttle-change
     * ramp's ~1.33/sample step and above the ~0.5 worst-case noise delta
     * during a held phase, and correctly recovers all 7 scripted phases.
     */
    @Test
    void aRealGeneratedRunProducesExactlyTheSevenScriptedPhases() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        SyntheticRunGenerator.GeneratedRun run = generator.generateScenarioCorpus(909L).cleanRuns().get(0);
        List<ChannelSample> n1 = run.channel(ChannelId.N1_PCT);

        RunSegmenter segmenter = new RunSegmenter(0.9, 5);
        List<Segment> segments = segmenter.segment(n1);

        List<SegmentType> types = segments.stream().map(Segment::type).toList();
        assertThat(types).containsExactly(
                SegmentType.STEADY_STATE, SegmentType.TRANSIENT, SegmentType.STEADY_STATE,
                SegmentType.TRANSIENT, SegmentType.STEADY_STATE, SegmentType.TRANSIENT, SegmentType.STEADY_STATE);

        long steadyCount = segments.stream().filter(s -> s.type() == SegmentType.STEADY_STATE).count();
        long transientCount = segments.stream().filter(s -> s.type() == SegmentType.TRANSIENT).count();
        assertThat(steadyCount).isEqualTo(4);
        assertThat(transientCount).isEqualTo(3);
    }
}
