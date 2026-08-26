package com.manas.enginetestcell.segmentation;

import com.manas.enginetestcell.model.ChannelSample;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Segments a run into steady-state points and transients using a
 * rate-of-change threshold on the primary channel (N1_PCT, a
 * throttle-command / low-pressure-spool-speed proxy): the per-sample delta
 * between consecutive primary-channel samples is classified SMOOTH (below
 * {@code stepThreshold}) or MOVING (at or above it), and a maximal run of
 * consecutive SMOOTH transitions is only promoted to a STEADY_STATE segment
 * once it is sustained for at least {@code windowSamples} samples; a
 * shorter smooth run (a lucky quiet moment inside an otherwise moving
 * transient) stays folded into the surrounding TRANSIENT segment. This is
 * the "below threshold sustained for a window = steady-state point, above
 * = transient" method the project spec calls for.
 *
 * <p>The tradeoff: a single global {@code windowSamples} is simple and
 * auditable, but it means a genuinely held point shorter than the window
 * (an engineer briefly pausing at a point before moving on) is reported as
 * transient. That is the deliberate choice here: a test-cell run review
 * that called every brief pause a "point" would produce far more segments
 * than an engineer would actually recognize as held conditions, and a
 * false STEADY_STATE claim is worse for a downstream data-reduction step
 * (which typically averages the point) than a missed one.
 */
public final class RunSegmenter {

    private final double stepThreshold;
    private final int windowSamples;

    public RunSegmenter(double stepThreshold, int windowSamples) {
        if (windowSamples < 2) {
            throw new IllegalArgumentException("windowSamples must be at least 2 (at least one transition)");
        }
        this.stepThreshold = stepThreshold;
        this.windowSamples = windowSamples;
    }

    public List<Segment> segment(List<ChannelSample> primaryChannelSamples) {
        List<ChannelSample> timeline = new ArrayList<>(primaryChannelSamples);
        timeline.sort(Comparator.comparingInt(ChannelSample::sequence));

        List<Segment> segments = new ArrayList<>();
        int n = timeline.size();
        if (n == 0) {
            return segments;
        }
        if (n == 1) {
            ChannelSample only = timeline.get(0);
            segments.add(new Segment(SegmentType.STEADY_STATE, only.sequence(), only.sequence(),
                    only.timestamp(), only.timestamp(), only.value()));
            return segments;
        }

        // One boolean per transition t (0-indexed), transition t is between
        // sample t and sample t+1; true means "smooth" (below threshold).
        boolean[] smooth = new boolean[n - 1];
        for (int t = 0; t < n - 1; t++) {
            double delta = Math.abs(timeline.get(t + 1).value() - timeline.get(t).value());
            smooth[t] = delta < stepThreshold;
        }

        // Required consecutive smooth transitions for a run of windowSamples
        // samples to count as sustained: windowSamples - 1.
        int requiredSmoothTransitions = windowSamples - 1;

        // Group transitions into maximal runs, then reclassify any smooth
        // run shorter than requiredSmoothTransitions as MOVING (folded into
        // the surrounding transient), then merge adjacent same-type runs.
        boolean[] isSteadyTransition = new boolean[n - 1];
        int t = 0;
        while (t < n - 1) {
            int runStart = t;
            boolean value = smooth[t];
            while (t < n - 1 && smooth[t] == value) {
                t++;
            }
            int runLength = t - runStart;
            boolean steady = value && runLength >= requiredSmoothTransitions;
            for (int k = runStart; k < t; k++) {
                isSteadyTransition[k] = steady;
            }
        }

        // Convert the per-transition classification into sample-index
        // segments. The first segment's sample range starts at sample 0;
        // every later segment's sample range starts one past the previous
        // segment's last sample, so the shared boundary sample (the pivot
        // of the transition where the type changes) is counted exactly
        // once, in the segment it transitions into.
        int sampleStart = 0;
        int transitionStart = 0;
        while (transitionStart < n - 1) {
            boolean steady = isSteadyTransition[transitionStart];
            int transitionEnd = transitionStart;
            while (transitionEnd < n - 1 && isSteadyTransition[transitionEnd] == steady) {
                transitionEnd++;
            }
            int sampleEnd = transitionEnd; // transitionEnd is exclusive over transitions => inclusive sample index
            segments.add(buildSegment(timeline, sampleStart, sampleEnd, steady));
            sampleStart = sampleEnd + 1;
            transitionStart = transitionEnd;
        }

        return segments;
    }

    private Segment buildSegment(List<ChannelSample> timeline, int startIdx, int endIdx, boolean steady) {
        double sum = 0;
        for (int i = startIdx; i <= endIdx; i++) {
            sum += timeline.get(i).value();
        }
        double mean = sum / (endIdx - startIdx + 1);
        return new Segment(
                steady ? SegmentType.STEADY_STATE : SegmentType.TRANSIENT,
                timeline.get(startIdx).sequence(),
                timeline.get(endIdx).sequence(),
                timeline.get(startIdx).timestamp(),
                timeline.get(endIdx).timestamp(),
                mean);
    }
}
