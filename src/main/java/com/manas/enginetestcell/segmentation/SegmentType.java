package com.manas.enginetestcell.segmentation;

/**
 * A run segment is either a held steady-state point (the primary channel's
 * rate of change stayed under threshold for a sustained window) or a
 * transient (everything else: spool-up, throttle transitions, spool-down,
 * and any blip too short to count as a held point).
 */
public enum SegmentType {
    STEADY_STATE,
    TRANSIENT
}
