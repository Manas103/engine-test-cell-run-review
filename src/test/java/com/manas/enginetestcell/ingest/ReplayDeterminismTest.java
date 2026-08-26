package com.manas.enginetestcell.ingest;

import com.manas.enginetestcell.generator.SyntheticRunGenerator;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.GeneratedRun;
import com.manas.enginetestcell.model.ChannelSample;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Claim: "a 5%-duplicated, out-of-order replay of 250,000 samples reaching
 * an identical final-state digest". Generates a single 250,000-sample run
 * (8 channels x 31,250 samples, no seeded faults), folds a clean in-order
 * ingest and a duplicated/shuffled replay of the exact same canonical
 * samples into two independent {@link RunIngestEngine} instances, and
 * diffs their final-state SHA-256 digests. Follows the same pattern used
 * by field-test-telemetry-reliability's ReplayInvarianceTest.
 *
 * <p>Raw counts are printed to stdout; {@code mvn -q -o test
 * -Dtest=ReplayDeterminismTest} output is committed at
 * {@code docs/replay_digest_output.txt}.
 */
class ReplayDeterminismTest {

    @Test
    void twoHundredFiftyThousandSampleRunReplaysWithFivePercentDuplicationOutOfOrderToAnIdenticalDigest() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        GeneratedRun run = generator.generateReplayRun(4242L);

        System.out.println("=== ReplayDeterminismTest ===");
        System.out.println("total samples: " + run.samples().size());
        assertThat(run.samples()).hasSize(250_000);

        RunIngestEngine cleanEngine = new RunIngestEngine();
        for (ChannelSample sample : run.samples()) {
            cleanEngine.ingest(sample);
        }
        String cleanDigest = StateDigestUtil.digest(cleanEngine.sortedByRun());

        List<ChannelSample> noisy = NoisyStreamBuilder.buildNoisyStream(run.samples(), 0.05, 1313L);
        int duplicatesInjected = noisy.size() - run.samples().size();

        RunIngestEngine noisyEngine = new RunIngestEngine();
        for (ChannelSample sample : noisy) {
            noisyEngine.ingest(sample);
        }
        String noisyDigest = StateDigestUtil.digest(noisyEngine.sortedByRun());

        System.out.println("noisy stream size (after 5% duplication + shuffle): " + noisy.size());
        System.out.println("duplicates injected: " + duplicatesInjected);
        System.out.println("clean-ingest distinct samples: " + cleanEngine.distinctSamplesSeen());
        System.out.println("noisy-replay distinct samples: " + noisyEngine.distinctSamplesSeen());
        System.out.println("clean final-state digest (SHA-256): " + cleanDigest);
        System.out.println("noisy final-state digest (SHA-256): " + noisyDigest);
        System.out.println("identical final state after noisy replay: " + cleanDigest.equals(noisyDigest));

        assertThat(cleanEngine.distinctSamplesSeen()).isEqualTo(250_000);
        assertThat(noisyEngine.distinctSamplesSeen()).isEqualTo(250_000);
        assertThat(noisyEngine.totalSampleCount()).isEqualTo(250_000);
        assertThat(duplicatesInjected).isCloseTo((int) Math.round(run.samples().size() * 0.05), org.assertj.core.data.Offset.offset(1));
        assertThat(noisyDigest).isEqualTo(cleanDigest);
    }
}
