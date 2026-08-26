package com.manas.enginetestcell.rules;

import com.manas.enginetestcell.model.ChannelId;

import java.util.EnumMap;
import java.util.Map;

/**
 * Physical and instrumentation limits per channel, shared by the synthetic
 * generator (which keeps normal profile data safely inside these bounds,
 * with a wide margin, so a clean run cannot randomly trip a rule) and
 * {@link RunReviewEngine} (which applies exactly these bounds to decide
 * what counts as a violation). Numbers are stated as engineering-plausible
 * for a small-to-mid turbofan or turboshaft test point, not measured from a
 * real engine; see the README's honest framing section.
 *
 * @param safeMin                  inclusive lower bound of the physically valid instrument range; a reading outside [safeMin, safeMax] is OUT_OF_RANGE_VALUE regardless of channel
 * @param safeMax                  inclusive upper bound of the physically valid instrument range
 * @param redlineRuleType          which named redline rule this channel carries, or null if this channel has no dedicated redline rule
 * @param redlineIsUpperBound      true if the redline is exceeded by going over redlineThreshold (EGT, vibration, overspeed); false if exceeded by going under it (oil pressure minimum)
 * @param redlineThreshold         the redline value itself; meaningless if redlineRuleType is null
 * @param maxNormalStepPerSample   the largest per-sample change the generator will ever produce under normal conditions
 * @param rateSpikeThreshold       a per-sample |delta| above this is flagged RATE_OF_CHANGE_SPIKE (always well above maxNormalStepPerSample)
 * @param nominalIntervalSeconds   the sampling cadence this channel is logged at
 * @param dropoutThresholdSeconds  a gap between consecutive samples above this is flagged DROPOUT_GAP
 * @param sustainedHoldCount       number of consecutive samples required to flag a redline or OUT_OF_RANGE_VALUE exceedance
 * @param flatlineHoldCount        number of consecutive identical-value samples required to flag STUCK_SENSOR_FLATLINE
 */
public record RedlineInstrumentLimits(
        double safeMin,
        double safeMax,
        FindingRuleType redlineRuleType,
        boolean redlineIsUpperBound,
        double redlineThreshold,
        double maxNormalStepPerSample,
        double rateSpikeThreshold,
        int nominalIntervalSeconds,
        int dropoutThresholdSeconds,
        int sustainedHoldCount,
        int flatlineHoldCount
) {

    private static final Map<ChannelId, RedlineInstrumentLimits> LIMITS = new EnumMap<>(ChannelId.class);

    static {
        // N1_PCT: primary throttle-proxy channel; carries OVERSPEED.
        LIMITS.put(ChannelId.N1_PCT, new RedlineInstrumentLimits(
                0, 112, FindingRuleType.OVERSPEED, true, 104.0,
                1.0, 6.0, 1, 8, 3, 12));

        // N2_PCT: no dedicated redline rule here; carries OUT_OF_RANGE_VALUE, DROPOUT_GAP, RATE_OF_CHANGE_SPIKE, STUCK_SENSOR_FLATLINE like every channel.
        LIMITS.put(ChannelId.N2_PCT, new RedlineInstrumentLimits(
                0, 112, null, true, Double.NaN,
                1.0, 6.0, 1, 8, 3, 12));

        // EGT_C: carries EGT_OVER_REDLINE.
        LIMITS.put(ChannelId.EGT_C, new RedlineInstrumentLimits(
                -40, 1100, FindingRuleType.EGT_OVER_REDLINE, true, 950.0,
                8.0, 60.0, 1, 8, 5, 12));

        // FUEL_FLOW_PPH: no dedicated redline rule.
        LIMITS.put(ChannelId.FUEL_FLOW_PPH, new RedlineInstrumentLimits(
                0, 3000, null, true, Double.NaN,
                20.0, 150.0, 1, 8, 3, 12));

        // OIL_PRESSURE_PSI: carries OIL_PRESSURE_UNDER_MINIMUM.
        LIMITS.put(ChannelId.OIL_PRESSURE_PSI, new RedlineInstrumentLimits(
                0, 120, FindingRuleType.OIL_PRESSURE_UNDER_MINIMUM, false, 35.0,
                2.0, 20.0, 1, 8, 5, 12));

        // OIL_TEMP_C: no dedicated redline rule.
        LIMITS.put(ChannelId.OIL_TEMP_C, new RedlineInstrumentLimits(
                -40, 180, null, true, Double.NaN,
                1.5, 12.0, 1, 8, 3, 12));

        // VIBRATION_IPS: carries VIBRATION_OVER_LIMIT.
        LIMITS.put(ChannelId.VIBRATION_IPS, new RedlineInstrumentLimits(
                0, 2.0, FindingRuleType.VIBRATION_OVER_LIMIT, true, 0.7,
                0.03, 0.25, 1, 8, 5, 12));

        // THRUST_LBF: no dedicated redline rule.
        LIMITS.put(ChannelId.THRUST_LBF, new RedlineInstrumentLimits(
                0, 25000, null, true, Double.NaN,
                150.0, 1200.0, 1, 8, 3, 12));
    }

    public static RedlineInstrumentLimits of(ChannelId channelId) {
        RedlineInstrumentLimits limits = LIMITS.get(channelId);
        if (limits == null) {
            throw new IllegalArgumentException("no RedlineInstrumentLimits registered for " + channelId);
        }
        return limits;
    }
}
