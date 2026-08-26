package com.manas.enginetestcell.rules;

/**
 * The eight named rules {@link RunReviewEngine} applies, split into two
 * families per the project spec: four redline rules (a physical limit a
 * healthy engine must never sustain) and four instrumentation-validity
 * rules (a sign the sensor or data link, not the engine, is misbehaving).
 * Each of the 40 seeded test scenarios injects exactly one instance of
 * exactly one of these eight rule types (5 scenarios per rule).
 */
public enum FindingRuleType {
    // Redline rules: a real physical exceedance.
    EGT_OVER_REDLINE,
    OIL_PRESSURE_UNDER_MINIMUM,
    VIBRATION_OVER_LIMIT,
    OVERSPEED,

    // Instrumentation-validity rules: the sensor or link, not the engine.
    STUCK_SENSOR_FLATLINE,
    DROPOUT_GAP,
    OUT_OF_RANGE_VALUE,
    RATE_OF_CHANGE_SPIKE
}
