package com.manas.enginetestcell.model;

/**
 * The eight instrumentation channels this project simulates on an engine
 * test-cell run. A real test cell carries far more channels (fuel and oil
 * temperature at multiple stations, exhaust probes per position, torque or
 * thrust load-cell redundancy); eight is enough to exercise every named
 * redline and instrumentation-validity rule
 * ({@link com.manas.enginetestcell.rules.FindingRuleType}) and the
 * steady-state / transient segmentation without inflating the synthetic
 * corpus past what this project needs to measure.
 *
 * <p>{@code N1_PCT} is the primary channel the segmentation logic reads
 * (see {@link com.manas.enginetestcell.segmentation.RunSegmenter}); it
 * stands in for a throttle-command / low-pressure-spool-speed signal, the
 * usual choice on a real test cell because it tracks commanded power
 * setting more directly than any single downstream channel.
 */
public enum ChannelId {
    N1_PCT,
    N2_PCT,
    EGT_C,
    FUEL_FLOW_PPH,
    OIL_PRESSURE_PSI,
    OIL_TEMP_C,
    VIBRATION_IPS,
    THRUST_LBF
}
