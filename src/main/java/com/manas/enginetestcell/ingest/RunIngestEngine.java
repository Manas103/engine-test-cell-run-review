package com.manas.enginetestcell.ingest;

import com.manas.enginetestcell.model.ChannelSample;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The real, in-memory ingest engine: hash-indexed dedup on
 * {@code (runId, channelId, sequence)} folding a flat stream of
 * {@link ChannelSample}s into a per-run sample set. This is the engine
 * measured by the replay-determinism test (claim: "a 5%-duplicated,
 * out-of-order replay of 250,000 samples reaching an identical final-state
 * digest"); it has no JPA or Spring dependency so the measurement runs in
 * plain memory, not against a database.
 *
 * <p>Samples are kept as an append list per run rather than a continuously
 * sorted structure during ingest: appending to an {@code ArrayList} and
 * sorting once at digest time is both simpler and faster than a
 * sorted-insert on every one of 250,000 samples, and the final digest is
 * defined over the sorted state regardless of ingest order, which is
 * exactly the property the replay-determinism claim needs.
 */
public final class RunIngestEngine {

    private final Set<String> seenKeys = new HashSet<>();
    private final Map<String, List<ChannelSample>> samplesByRun = new LinkedHashMap<>();

    public synchronized boolean ingest(ChannelSample sample) {
        String key = dedupKey(sample);
        if (!seenKeys.add(key)) {
            return false; // duplicate delivery, inert
        }
        samplesByRun.computeIfAbsent(sample.runId(), k -> new ArrayList<>()).add(sample);
        return true;
    }

    public synchronized int distinctSamplesSeen() {
        return seenKeys.size();
    }

    public synchronized int runCount() {
        return samplesByRun.size();
    }

    public synchronized int totalSampleCount() {
        int total = 0;
        for (List<ChannelSample> samples : samplesByRun.values()) {
            total += samples.size();
        }
        return total;
    }

    /**
     * A defensive copy of every run's samples, sorted deterministically by
     * (channelId, sequence) so the sort order itself never depends on
     * ingest order. This is the state the SHA-256 digest is computed over;
     * see {@link StateDigestUtil}.
     */
    public synchronized Map<String, List<ChannelSample>> sortedByRun() {
        Map<String, List<ChannelSample>> out = new LinkedHashMap<>();
        List<String> runIds = new ArrayList<>(samplesByRun.keySet());
        runIds.sort(String::compareTo);
        for (String runId : runIds) {
            List<ChannelSample> samples = new ArrayList<>(samplesByRun.get(runId));
            samples.sort(
                    java.util.Comparator.comparing((ChannelSample s) -> s.channelId().name())
                            .thenComparingInt(ChannelSample::sequence));
            out.put(runId, samples);
        }
        return out;
    }

    private static String dedupKey(ChannelSample sample) {
        return sample.runId() + "|" + sample.channelId() + "|" + sample.sequence();
    }
}
