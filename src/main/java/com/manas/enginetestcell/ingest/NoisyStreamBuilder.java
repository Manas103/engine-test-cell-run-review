package com.manas.enginetestcell.ingest;

import com.manas.enginetestcell.model.ChannelSample;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Turns a canonical, in-order sample list into a noisy one: a configurable
 * fraction of samples are redelivered (the exact same sample, same
 * {@code (runId, channelId, sequence)}, simulating a data-acquisition link
 * that buffered and resent a block it was not sure had arrived, not a
 * distinct new reading), and the whole combined list is shuffled,
 * reordering samples both across channels and within a single channel's
 * own timeline.
 */
public final class NoisyStreamBuilder {

    public static List<ChannelSample> buildNoisyStream(List<ChannelSample> canonical, double duplicateFraction, long seed) {
        Random random = new Random(seed);
        List<ChannelSample> noisy = new ArrayList<>(canonical);
        int duplicateCount = (int) Math.round(canonical.size() * duplicateFraction);
        for (int i = 0; i < duplicateCount; i++) {
            noisy.add(canonical.get(random.nextInt(canonical.size())));
        }
        Collections.shuffle(noisy, random);
        return noisy;
    }

    private NoisyStreamBuilder() {
    }
}
