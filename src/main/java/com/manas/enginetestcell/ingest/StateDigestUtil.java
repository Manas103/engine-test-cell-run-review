package com.manas.enginetestcell.ingest;

import com.manas.enginetestcell.model.ChannelSample;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;

/**
 * Canonical serialization and SHA-256 digest of a set of per-run sample
 * lists, as produced by {@link RunIngestEngine#sortedByRun()}. Every field
 * of {@link ChannelSample} is part of the digest input: unlike a system
 * where a transport-level delivery id is distinct from the logical sample
 * identity, here {@code (runId, channelId, sequence)} both is the dedup key
 * and fully determines {@code timestamp} and {@code value} for a given
 * acquisition, so a clean, in-order ingest and a duplicated, shuffled
 * replay of the same canonical sample set produce byte-identical digest
 * input whenever they truly agree, and a genuinely different final state
 * (a lost or corrupted sample) is guaranteed to produce a different digest.
 */
public final class StateDigestUtil {

    public static String digest(Map<String, List<ChannelSample>> sortedByRun) {
        StringBuilder canonical = new StringBuilder();
        List<String> runIds = sortedByRun.keySet().stream().sorted().toList();
        for (String runId : runIds) {
            for (ChannelSample sample : sortedByRun.get(runId)) {
                canonical.append(sample.runId())
                        .append('|').append(sample.channelId())
                        .append('|').append(sample.sequence())
                        .append('|').append(sample.timestamp())
                        .append('|').append(sample.value())
                        .append('\n');
            }
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private StateDigestUtil() {
    }
}
