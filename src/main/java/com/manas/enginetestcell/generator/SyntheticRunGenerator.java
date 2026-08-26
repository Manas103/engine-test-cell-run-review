package com.manas.enginetestcell.generator;

import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.model.ChannelSample;
import com.manas.enginetestcell.rules.FindingRuleType;
import com.manas.enginetestcell.rules.RedlineInstrumentLimits;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.DoublePredicate;

/**
 * Produces a seeded, deterministic synthetic engine test-cell run: eight
 * instrumentation channels correlated to a scripted N1 (throttle-proxy)
 * profile with genuine idle / spool-up / cruise / throttle-change / cruise
 * / spool-down / idle phases, so the segmentation logic in
 * {@link com.manas.enginetestcell.segmentation.RunSegmenter} has real held
 * points and real transients to find, not just noise. There is no real
 * engine, test cell, or data-acquisition system behind any of it; see the
 * README's honest framing section. This is a Java-side generator with the
 * same channel and rule spec as the standalone Python generator
 * ({@code sim/generate_run.py}); the two are independent implementations
 * of the same spec and are not required to produce identical output, only
 * to conform to the same channels, phases and thresholds (see
 * {@link RedlineInstrumentLimits}).
 *
 * <p>{@link #generateScenarioCorpus(long)} produces 40 seeded scenarios (5
 * per each of the 8 named rules in {@link FindingRuleType}, one fault per
 * run) and 40 separate clean runs with no seeded fault at all, the corpus
 * this project's "40 of 40 caught" and "0 false flags across 40 clean
 * runs" claims are measured against.
 *
 * <p>{@link #generateReplayRun(long)} is a separate, single 250,000-sample
 * run (no seeded faults, not part of the scenario corpus above) used only
 * by the replay-determinism measurement.
 */
public final class SyntheticRunGenerator {

    private static final ChannelId PRIMARY_CHANNEL = ChannelId.N1_PCT;
    private static final int SAMPLES_PER_RUN = 240; // idle 30 + ramp 15 + cruise 60 + ramp 15 + cruise 60 + ramp 15 + idle 45
    private static final Instant BASE = Instant.parse("2026-06-01T00:00:00Z");
    private static final long RUN_SPACING_SECONDS = 2_000L;

    private static final double IDLE_N1 = 20.0;
    private static final double CRUISE1_N1 = 65.0;
    private static final double CRUISE2_N1 = 85.0;
    private static final double N1_NOISE = 0.25;
    private static final double N1_RAMP_STEP = 3.0;

    public record GeneratedRun(String runId, List<ChannelSample> samples) {
        public List<ChannelSample> channel(ChannelId channelId) {
            List<ChannelSample> out = new ArrayList<>();
            for (ChannelSample s : samples) {
                if (s.channelId() == channelId) {
                    out.add(s);
                }
            }
            out.sort(java.util.Comparator.comparingInt(ChannelSample::sequence));
            return out;
        }
    }

    public record SeededFault(
            FindingRuleType ruleType,
            String runId,
            ChannelId channelId,
            List<Integer> triggeringSequences
    ) {
    }

    public record ScenarioCorpus(
            List<GeneratedRun> seededRuns,
            List<SeededFault> seededFaults,
            List<GeneratedRun> cleanRuns
    ) {
    }

    /**
     * Which channel each named rule's seeded scenarios target. Chosen so
     * that no two rules ever compete for the same channel in a way that
     * could make one injection accidentally trigger a second, unrelated
     * rule (OUT_OF_RANGE_VALUE lives on N2_PCT, not N1_PCT, specifically so
     * it never interacts with N1's own OVERSPEED redline).
     */
    private static ChannelId targetChannelFor(FindingRuleType ruleType) {
        return switch (ruleType) {
            case OVERSPEED -> ChannelId.N1_PCT;
            case EGT_OVER_REDLINE -> ChannelId.EGT_C;
            case OIL_PRESSURE_UNDER_MINIMUM -> ChannelId.OIL_PRESSURE_PSI;
            case VIBRATION_OVER_LIMIT -> ChannelId.VIBRATION_IPS;
            case OUT_OF_RANGE_VALUE -> ChannelId.N2_PCT;
            case STUCK_SENSOR_FLATLINE -> ChannelId.OIL_TEMP_C;
            case DROPOUT_GAP -> ChannelId.FUEL_FLOW_PPH;
            case RATE_OF_CHANGE_SPIKE -> ChannelId.THRUST_LBF;
        };
    }

    public ScenarioCorpus generateScenarioCorpus(long seed) {
        Random random = new Random(seed);
        List<GeneratedRun> seededRuns = new ArrayList<>(40);
        List<SeededFault> seededFaults = new ArrayList<>(40);
        List<GeneratedRun> cleanRuns = new ArrayList<>(40);

        int runIndex = 0;
        FindingRuleType[] ruleTypes = FindingRuleType.values(); // 8 rules
        for (FindingRuleType ruleType : ruleTypes) {
            for (int rep = 0; rep < 5; rep++, runIndex++) {
                String runId = "SEEDED-%04d".formatted(runIndex);
                Instant runStart = BASE.plusSeconds(runIndex * RUN_SPACING_SECONDS);
                SeededFault[] captured = new SeededFault[1];
                GeneratedRun run = generateRun(random, runId, runStart, ruleType, captured);
                seededRuns.add(run);
                seededFaults.add(captured[0]);
            }
        }

        for (int i = 0; i < 40; i++, runIndex++) {
            String runId = "CLEAN-%04d".formatted(i);
            Instant runStart = BASE.plusSeconds(runIndex * RUN_SPACING_SECONDS);
            cleanRuns.add(generateRun(random, runId, runStart, null, new SeededFault[1]));
        }

        return new ScenarioCorpus(seededRuns, seededFaults, cleanRuns);
    }

    public GeneratedRun generateReplayRun(long seed) {
        Random random = new Random(seed);
        String runId = "REPLAY-RUN";
        Instant runStart = BASE.plusSeconds(999_999L);
        int samplesPerChannel = 31_250; // 8 channels x 31,250 = 250,000
        List<ChannelSample> samples = new ArrayList<>(samplesPerChannel * ChannelId.values().length);
        for (ChannelId channelId : ChannelId.values()) {
            RedlineInstrumentLimits limits = RedlineInstrumentLimits.of(channelId);
            double range = limits.safeMax() - limits.safeMin();
            double innerMin = limits.safeMin() + 0.35 * range;
            double innerMax = limits.safeMax() - 0.35 * range;
            double mid = (innerMin + innerMax) / 2.0;
            double value = mid;
            for (int i = 0; i < samplesPerChannel; i++) {
                double step = (random.nextDouble() * 2 - 1) * limits.maxNormalStepPerSample() * 0.3;
                double reversion = 0.08 * (value - mid);
                value = value + step - reversion;
                value = Math.max(innerMin, Math.min(innerMax, value));
                samples.add(new ChannelSample(runId, channelId, i, runStart.plusSeconds(i), value));
            }
        }
        return new GeneratedRun(runId, samples);
    }

    // ---- run generation -------------------------------------------------

    private GeneratedRun generateRun(Random random, String runId, Instant runStart,
                                      FindingRuleType injectedRule, SeededFault[] capturedOut) {
        double[] n1Profile = buildN1Profile(random);
        List<ChannelSample> samples = new ArrayList<>(SAMPLES_PER_RUN * ChannelId.values().length);

        for (ChannelId channelId : ChannelId.values()) {
            double[] values = deriveChannel(channelId, n1Profile, random);
            int[] sequences = new int[SAMPLES_PER_RUN];
            for (int i = 0; i < SAMPLES_PER_RUN; i++) {
                sequences[i] = i;
            }
            boolean[] excluded = new boolean[SAMPLES_PER_RUN];

            List<Integer> triggering = null;
            if (injectedRule != null && targetChannelFor(injectedRule) == channelId) {
                if (injectedRule == FindingRuleType.DROPOUT_GAP) {
                    int gapLength = RedlineInstrumentLimits.of(channelId).dropoutThresholdSeconds() + 5;
                    triggering = injectDropoutGap(excluded, sequences, gapLength);
                } else {
                    triggering = inject(injectedRule, values, sequences);
                }
            }

            for (int i = 0; i < SAMPLES_PER_RUN; i++) {
                if (excluded[i]) {
                    continue; // a real dropout means this sample was never sent, not sent and lost after arriving
                }
                samples.add(new ChannelSample(runId, channelId, i,
                        runStart.plusSeconds((long) i * RedlineInstrumentLimits.of(channelId).nominalIntervalSeconds()),
                        values[i]));
            }

            if (triggering != null) {
                capturedOut[0] = new SeededFault(injectedRule, runId, channelId, triggering);
            }
        }

        return new GeneratedRun(runId, samples);
    }

    /**
     * The scripted N1 (throttle-proxy) profile: idle, ramp to cruise 1,
     * hold, ramp to cruise 2, hold, ramp down, idle. Small noise is added
     * within each held phase so the phase is not perfectly flat (a real
     * sensor never is), but kept far under the segmentation step threshold
     * so held phases classify as STEADY_STATE and ramps, whose per-sample
     * step is an order of magnitude larger, classify as TRANSIENT.
     */
    private double[] buildN1Profile(Random random) {
        double[] values = new double[SAMPLES_PER_RUN];
        int i = 0;
        i = holdPhase(values, i, 30, IDLE_N1, random);
        i = rampPhase(values, i, 15, IDLE_N1, CRUISE1_N1, random);
        i = holdPhase(values, i, 60, CRUISE1_N1, random);
        i = rampPhase(values, i, 15, CRUISE1_N1, CRUISE2_N1, random);
        i = holdPhase(values, i, 60, CRUISE2_N1, random);
        i = rampPhase(values, i, 15, CRUISE2_N1, IDLE_N1, random);
        holdPhase(values, i, SAMPLES_PER_RUN - i, IDLE_N1, random);
        return values;
    }

    private int holdPhase(double[] values, int start, int length, double level, Random random) {
        for (int i = start; i < start + length; i++) {
            values[i] = level + (random.nextDouble() * 2 - 1) * N1_NOISE;
        }
        return start + length;
    }

    private int rampPhase(double[] values, int start, int length, double from, double to, Random random) {
        double step = (to - from) / length;
        double current = from;
        for (int i = start; i < start + length; i++) {
            current += step;
            values[i] = current + (random.nextDouble() * 2 - 1) * (N1_NOISE * 0.5);
        }
        return start + length;
    }

    /** Deterministic-plus-noise derivation of every non-primary channel from
     * the N1 profile, tuned so normal operation stays with wide margin
     * inside both the physical range and (where the channel carries one)
     * the redline, per {@link RedlineInstrumentLimits}. */
    private double[] deriveChannel(ChannelId channelId, double[] n1Profile, Random random) {
        double[] values = new double[SAMPLES_PER_RUN];
        for (int i = 0; i < SAMPLES_PER_RUN; i++) {
            double n1 = n1Profile[i];
            double base = switch (channelId) {
                case N1_PCT -> n1;
                case N2_PCT -> n1 + 5.0;
                case EGT_C -> 300.0 + 6.5 * n1;
                case FUEL_FLOW_PPH -> 200.0 + 18.0 * n1;
                case OIL_PRESSURE_PSI -> 65.0 + 0.05 * n1;
                case OIL_TEMP_C -> 70.0 + 0.15 * n1;
                case VIBRATION_IPS -> 0.15 + 0.003 * n1;
                case THRUST_LBF -> 500.0 + 180.0 * n1;
            };
            double noiseAmplitude = switch (channelId) {
                case N1_PCT -> 0.0; // already noised in buildN1Profile
                case N2_PCT -> 0.3;
                case EGT_C -> 3.0;
                case FUEL_FLOW_PPH -> 10.0;
                case OIL_PRESSURE_PSI -> 1.5;
                case OIL_TEMP_C -> 1.0;
                case VIBRATION_IPS -> 0.015;
                case THRUST_LBF -> 30.0;
            };
            values[i] = base + (random.nextDouble() * 2 - 1) * noiseAmplitude;
        }
        return values;
    }

    // ---- fault injection --------------------------------------------------

    private List<Integer> inject(FindingRuleType ruleType, double[] values, int[] sequences) {
        RedlineInstrumentLimits limits = RedlineInstrumentLimits.of(targetChannelFor(ruleType));
        return switch (ruleType) {
            case OVERSPEED, EGT_OVER_REDLINE, VIBRATION_OVER_LIMIT ->
                    injectSustainedCrossing(values, sequences, limits.redlineThreshold() + marginAbove(limits),
                            limits.maxNormalStepPerSample() * 0.9, limits.sustainedHoldCount() + 1,
                            v -> v > limits.redlineThreshold());
            case OIL_PRESSURE_UNDER_MINIMUM ->
                    injectSustainedCrossing(values, sequences, limits.redlineThreshold() - marginBelow(limits),
                            limits.maxNormalStepPerSample() * 0.9, limits.sustainedHoldCount() + 1,
                            v -> v < limits.redlineThreshold());
            case OUT_OF_RANGE_VALUE ->
                    injectSustainedCrossing(values, sequences, limits.safeMax() + 5 * limits.maxNormalStepPerSample(),
                            limits.maxNormalStepPerSample() * 0.9, limits.sustainedHoldCount() + 1,
                            v -> v < limits.safeMin() || v > limits.safeMax());
            case STUCK_SENSOR_FLATLINE -> injectFlatline(values, sequences, limits.flatlineHoldCount() + 3);
            case RATE_OF_CHANGE_SPIKE -> injectRateSpike(values, sequences, limits.rateSpikeThreshold());
            case DROPOUT_GAP -> throw new IllegalStateException("DROPOUT_GAP is handled specially in generateRun");
        };
    }

    private double marginAbove(RedlineInstrumentLimits limits) {
        return 3 * limits.maxNormalStepPerSample();
    }

    private double marginBelow(RedlineInstrumentLimits limits) {
        return 3 * limits.maxNormalStepPerSample();
    }

    /**
     * Ramps from the value just before {@code start} toward
     * {@code plateauValue} one {@code rampStep}-sized step at a time, holds
     * the plateau for {@code holdCount} samples, then ramps back toward
     * whatever the channel's original (pre-injection) value at the
     * reconnect point was. Ramping in and out, rather than jumping
     * directly, keeps every single-step delta, including the boundary
     * steps, under the channel's own rate-of-change threshold, so this
     * injection trips exactly the intended rule and not a spurious
     * RATE_OF_CHANGE_SPIKE at the entry or exit edge (the same technique
     * used by this portfolio's field-test-telemetry-reliability repo for
     * its STUCK_OUT_OF_RANGE injection).
     *
     * <p>The returned triggering sequence list is computed by re-scanning
     * the actually-written values with {@code predicate} after the ramp is
     * applied, not by assuming the "hold" window is the whole crossing
     * extent: the ramp steps themselves can cross the predicate boundary
     * for a sample or two before the hold starts or after it ends, and the
     * seeded event's own metadata must match whatever a correct rule
     * engine finds, not just the intended hold.
     */
    private List<Integer> injectSustainedCrossing(double[] values, int[] sequences, double plateauValue,
                                                   double rampStep, int holdCount, DoublePredicate predicate) {
        int start = values.length / 3;
        double[] original = values.clone();

        int i = start;
        double current = values[start - 1];
        boolean goingUp = plateauValue >= current;
        while (i < values.length && (goingUp ? current < plateauValue : current > plateauValue)) {
            current = goingUp ? Math.min(plateauValue, current + rampStep) : Math.max(plateauValue, current - rampStep);
            values[i] = current;
            i++;
        }

        int holdEnd = Math.min(values.length, i + holdCount);
        for (; i < holdEnd; i++) {
            values[i] = plateauValue;
        }

        double reconnectTarget = i < original.length ? original[i] : original[original.length - 1];
        current = plateauValue;
        boolean descendingBack = reconnectTarget <= current;
        int guard = 0;
        while (i < values.length && guard < values.length
                && (descendingBack ? current > reconnectTarget : current < reconnectTarget)) {
            current = descendingBack ? Math.max(reconnectTarget, current - rampStep) : Math.min(reconnectTarget, current + rampStep);
            values[i] = current;
            i++;
            guard++;
        }
        // Everything from here to the end of the array keeps its original
        // (pre-injection) value; the ramp-back's last step already lands at
        // or very near that original value, so the final reconnection step
        // also stays under the rate-of-change threshold.

        List<Integer> triggering = new ArrayList<>();
        for (int j = start; j < values.length; j++) {
            if (predicate.test(values[j])) {
                triggering.add(sequences[j]);
            } else if (!triggering.isEmpty()) {
                // Contiguous extent only: stop once we leave the crossing region.
                break;
            }
        }
        return triggering;
    }

    /**
     * Freezes the channel at its current value for {@code holdCount}
     * samples starting a third of the way into the run (a genuinely stuck
     * sensor reports the exact same reading over and over); resumes the
     * natural profile from that frozen value afterward.
     *
     * <p>The frozen value is deliberately taken from the sample
     * immediately before {@code start} ({@code values[start - 1]}), so
     * that sample's own value is, by construction, equal to the frozen
     * run. An earlier version of this method reported only the explicitly
     * overwritten indices ({@code [start, start + holdCount)}) as the
     * triggering set, which {@code RunReviewEngineSeededFaultTest} caught
     * as a mismatch: {@link com.manas.enginetestcell.rules.RunReviewEngine}
     * correctly detects the true maximal contiguous run of equal values,
     * which includes that one earlier sample too, since it happens to
     * carry the same value as the frozen run beside it. The fix is to
     * re-scan the actually-written array for the true contiguous
     * equal-value extent, the same technique already used by
     * {@link #injectSustainedCrossing} for the redline and out-of-range
     * injections, rather than assume the intended hold window is the
     * whole story.
     */
    private List<Integer> injectFlatline(double[] values, int[] sequences, int holdCount) {
        int start = values.length / 3;
        double frozen = values[start - 1];
        int end = Math.min(values.length, start + holdCount);
        for (int i = start; i < end; i++) {
            values[i] = frozen;
        }

        int extentStart = start;
        while (extentStart - 1 >= 0 && values[extentStart - 1] == frozen) {
            extentStart--;
        }
        int extentEnd = end; // exclusive
        while (extentEnd < values.length && values[extentEnd] == frozen) {
            extentEnd++;
        }

        List<Integer> triggering = new ArrayList<>();
        for (int i = extentStart; i < extentEnd; i++) {
            triggering.add(sequences[i]);
        }
        return triggering;
    }

    /** Marks {@code gapLength} consecutive sequence indices, starting a
     * third of the way into the run, as excluded (never emitted as
     * ChannelSamples by the caller), so the timestamp gap between the
     * surviving bracketing samples exceeds the dropout threshold. A real
     * dropout means those samples were never sent, not that they were sent
     * and lost after arriving here; sequence numbers are not renumbered.
     * Returns the sequence numbers of the two bracketing (surviving)
     * samples, the rows a reviewer should cite. */
    private List<Integer> injectDropoutGap(boolean[] excluded, int[] sequences, int gapLength) {
        int start = excluded.length / 3;
        int before = start - 1;
        int after = Math.min(excluded.length - 1, start + gapLength);
        for (int i = start; i < after; i++) {
            excluded[i] = true;
        }
        return List.of(sequences[before], sequences[after]);
    }

    /** Forces the very last sample of the run to jump far beyond the
     * rate-of-change threshold relative to its predecessor. Placing the
     * spike at the last index, not an interior one, avoids a second,
     * unwanted transition when the timeline "returns" to its next
     * (unmodified) value. */
    private List<Integer> injectRateSpike(double[] values, int[] sequences, double rateSpikeThreshold) {
        int spikeIndex = values.length - 1;
        double jump = rateSpikeThreshold * 3;
        values[spikeIndex] = values[spikeIndex - 1] + jump;
        return List.of(sequences[spikeIndex - 1], sequences[spikeIndex]);
    }
}
