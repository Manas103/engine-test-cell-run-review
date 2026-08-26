package com.manas.enginetestcell.segmentation;

import java.time.Instant;

/**
 * One contiguous run of primary-channel samples, all of the same
 * {@link SegmentType}. {@code startSequence}/{@code endSequence} are
 * inclusive; every sample in the run belongs to exactly one segment, and
 * segments are produced in ascending, non-overlapping sequence order (see
 * {@link RunSegmenter}'s invariant tests).
 */
public record Segment(
        SegmentType type,
        int startSequence,
        int endSequence,
        Instant startTime,
        Instant endTime,
        double meanPrimaryValue
) {
    public int sampleCount() {
        return endSequence - startSequence + 1;
    }
}
