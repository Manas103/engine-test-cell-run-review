package com.manas.enginetestcell.model;

import java.time.Instant;

/**
 * One instrumentation sample as it comes off an engine test-cell data
 * acquisition system. {@code (runId, channelId, sequence)} is the
 * idempotency key: a data-acquisition link that drops and resends its
 * buffered block carries the same triple on the redelivered rows, and
 * double-counting a sample (in particular a fault-adjacent one) would
 * corrupt a run review the same way a double-counted trade would corrupt
 * a P&amp;L. Two {@code ChannelSample} instances with the same
 * {@code (runId, channelId, sequence)} are the same delivery attempt of the
 * same logical sample, not two different samples, no matter how many times
 * the transport redelivers it.
 *
 * @param runId      the bounded test-cell run this sample belongs to
 * @param channelId  which instrumentation channel this sample is on
 * @param sequence   the channel-local sample index assigned at acquisition time; the third leg of the dedup key
 * @param timestamp  logical sample time (not delivery/ingest time)
 * @param value      the decoded engineering-unit value for this channel
 */
public record ChannelSample(
        String runId,
        ChannelId channelId,
        int sequence,
        Instant timestamp,
        double value
) {
}
