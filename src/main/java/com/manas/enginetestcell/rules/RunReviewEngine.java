package com.manas.enginetestcell.rules;

import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.model.ChannelSample;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The real, fast rule engine: one hash-grouping pass to bucket samples by
 * channel, then one sorted pass per channel that evaluates all four redline
 * / instrumentation-validity checks together. Diffed exactly against the
 * independent Python reference oracle ({@code oracle/reference_oracle.py})
 * by {@code ReferenceOracleDiffTest}, which shells out to it, rather than
 * trusted because this engine's output "looks plausible".
 *
 * <p>Every flagged {@link RunFinding} names the exact channel-local
 * sequence numbers of the triggering samples, not just a count, per the
 * project's requirement.
 */
public final class RunReviewEngine {

    public List<RunFinding> review(List<ChannelSample> runSamples) {
        Map<ChannelId, List<ChannelSample>> byChannel = new LinkedHashMap<>();
        for (ChannelSample sample : runSamples) {
            byChannel.computeIfAbsent(sample.channelId(), k -> new ArrayList<>()).add(sample);
        }

        List<RunFinding> findings = new ArrayList<>();
        for (List<ChannelSample> group : byChannel.values()) {
            List<ChannelSample> timeline = new ArrayList<>(group);
            timeline.sort(Comparator.comparingInt(ChannelSample::sequence));
            findings.addAll(reviewChannelTimeline(timeline));
        }
        return findings;
    }

    private List<RunFinding> reviewChannelTimeline(List<ChannelSample> timeline) {
        List<RunFinding> findings = new ArrayList<>();
        if (timeline.isEmpty()) {
            return findings;
        }
        ChannelId channelId = timeline.get(0).channelId();
        String runId = timeline.get(0).runId();
        RedlineInstrumentLimits limits = RedlineInstrumentLimits.of(channelId);

        findings.addAll(detectSustainedRun(timeline, runId, channelId, limits,
                v -> outOfPhysicalRange(v, limits), limits.sustainedHoldCount(),
                FindingRuleType.OUT_OF_RANGE_VALUE,
                "consecutive samples outside the physically valid range [" + limits.safeMin() + ", " + limits.safeMax() + "]"));

        if (limits.redlineRuleType() != null) {
            findings.addAll(detectSustainedRun(timeline, runId, channelId, limits,
                    v -> exceedsRedline(v, limits), limits.sustainedHoldCount(),
                    limits.redlineRuleType(),
                    "consecutive samples " + (limits.redlineIsUpperBound() ? "above" : "below")
                            + " the redline of " + limits.redlineThreshold()));
        }

        findings.addAll(detectFlatline(timeline, runId, channelId, limits));

        // DROPOUT_GAP and RATE_OF_CHANGE_SPIKE: one pass over consecutive pairs.
        for (int i = 1; i < timeline.size(); i++) {
            ChannelSample prev = timeline.get(i - 1);
            ChannelSample curr = timeline.get(i);

            long gapSeconds = Duration.between(prev.timestamp(), curr.timestamp()).getSeconds();
            if (gapSeconds > limits.dropoutThresholdSeconds()) {
                findings.add(new RunFinding(FindingRuleType.DROPOUT_GAP, runId, channelId,
                        List.of(prev.sequence(), curr.sequence()),
                        "gap of " + gapSeconds + "s between consecutive samples exceeds the "
                                + limits.dropoutThresholdSeconds() + "s dropout threshold"));
            }

            double delta = Math.abs(curr.value() - prev.value());
            if (delta > limits.rateSpikeThreshold()) {
                findings.add(new RunFinding(FindingRuleType.RATE_OF_CHANGE_SPIKE, runId, channelId,
                        List.of(prev.sequence(), curr.sequence()),
                        "single-sample change of " + delta + " exceeds the rate-of-change threshold of "
                                + limits.rateSpikeThreshold()));
            }
        }

        return findings;
    }

    private interface ValuePredicate {
        boolean test(double value);
    }

    /**
     * Scans {@code timeline} for maximal contiguous runs of samples that
     * satisfy {@code predicate}, and flags each run whose length meets
     * {@code holdCount} as one finding naming every sample in the run. Used
     * by both OUT_OF_RANGE_VALUE and every per-channel redline rule; the
     * shared implementation is what makes it safe to add a ninth rule of
     * the same "sustained threshold crossing" shape later without a second
     * hand-written scan.
     */
    private List<RunFinding> detectSustainedRun(List<ChannelSample> timeline, String runId, ChannelId channelId,
                                                 RedlineInstrumentLimits limits, ValuePredicate predicate,
                                                 int holdCount, FindingRuleType ruleType, String descriptionSuffix) {
        List<RunFinding> findings = new ArrayList<>();
        int runStart = -1;
        for (int i = 0; i < timeline.size(); i++) {
            boolean matches = predicate.test(timeline.get(i).value());
            if (matches) {
                if (runStart == -1) {
                    runStart = i;
                }
            } else if (runStart != -1) {
                flagIfLongEnough(timeline, runStart, i - 1, holdCount, runId, channelId, ruleType, descriptionSuffix, findings);
                runStart = -1;
            }
        }
        if (runStart != -1) {
            flagIfLongEnough(timeline, runStart, timeline.size() - 1, holdCount, runId, channelId, ruleType, descriptionSuffix, findings);
        }
        return findings;
    }

    private void flagIfLongEnough(List<ChannelSample> timeline, int runStart, int runEnd, int holdCount,
                                   String runId, ChannelId channelId, FindingRuleType ruleType,
                                   String descriptionSuffix, List<RunFinding> findings) {
        int length = runEnd - runStart + 1;
        if (length < holdCount) {
            return;
        }
        List<Integer> triggeringSequences = new ArrayList<>(length);
        for (int i = runStart; i <= runEnd; i++) {
            triggeringSequences.add(timeline.get(i).sequence());
        }
        findings.add(new RunFinding(ruleType, runId, channelId, triggeringSequences,
                length + " " + descriptionSuffix));
    }

    /**
     * STUCK_SENSOR_FLATLINE: a maximal contiguous run of samples whose
     * value never changes at all (delta exactly 0.0) is what a genuinely
     * stuck (frozen) sensor looks like; normal instrumentation noise, even
     * during a held steady-state point, always has some nonzero jitter.
     * Flagged when the flatlined run reaches {@code flatlineHoldCount}.
     */
    private List<RunFinding> detectFlatline(List<ChannelSample> timeline, String runId, ChannelId channelId,
                                             RedlineInstrumentLimits limits) {
        List<RunFinding> findings = new ArrayList<>();
        if (timeline.isEmpty()) {
            return findings;
        }
        int runStart = 0;
        for (int i = 1; i <= timeline.size(); i++) {
            boolean sameAsPrevious = i < timeline.size() && timeline.get(i).value() == timeline.get(i - 1).value();
            if (!sameAsPrevious) {
                int length = i - runStart;
                if (length >= limits.flatlineHoldCount()) {
                    List<Integer> triggeringSequences = new ArrayList<>(length);
                    for (int j = runStart; j < i; j++) {
                        triggeringSequences.add(timeline.get(j).sequence());
                    }
                    findings.add(new RunFinding(FindingRuleType.STUCK_SENSOR_FLATLINE, runId, channelId,
                            triggeringSequences, length + " consecutive samples with an identical value (flatlined channel)"));
                }
                runStart = i;
            }
        }
        return findings;
    }

    private boolean outOfPhysicalRange(double value, RedlineInstrumentLimits limits) {
        return value < limits.safeMin() || value > limits.safeMax();
    }

    private boolean exceedsRedline(double value, RedlineInstrumentLimits limits) {
        return limits.redlineIsUpperBound() ? value > limits.redlineThreshold() : value < limits.redlineThreshold();
    }
}
