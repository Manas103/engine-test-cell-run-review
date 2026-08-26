package com.manas.enginetestcell.rules;

import com.manas.enginetestcell.generator.SyntheticRunGenerator;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.GeneratedRun;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.ScenarioCorpus;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.SeededFault;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Claim: "40 of 40 seeded exceedances and instrumentation faults flagged
 * with the exact triggering samples". Each of the 40 seeded scenarios
 * injects exactly one fault (5 per each of the 8 named rules); this test
 * asserts {@link RunReviewEngine} flags the expected rule on the expected
 * channel naming exactly the seeded triggering sequence numbers, for every
 * one of the 40.
 *
 * <p>Raw counts are printed to stdout; {@code mvn -q -o test
 * -Dtest=RunReviewEngineSeededFaultTest} output is committed at
 * {@code docs/test_output.txt}.
 */
class RunReviewEngineSeededFaultTest {

    @Test
    void fortyOfFortySeededFaultsAreFlaggedWithExactTriggeringSamples() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        ScenarioCorpus corpus = generator.generateScenarioCorpus(2026L);
        assertThat(corpus.seededRuns()).hasSize(40);
        assertThat(corpus.seededFaults()).hasSize(40);

        RunReviewEngine engine = new RunReviewEngine();
        int caught = 0;
        System.out.println("=== RunReviewEngineSeededFaultTest: 40 seeded scenarios ===");
        for (int i = 0; i < corpus.seededRuns().size(); i++) {
            GeneratedRun run = corpus.seededRuns().get(i);
            SeededFault seeded = corpus.seededFaults().get(i);
            List<RunFinding> findings = engine.review(run.samples());

            RunFinding match = null;
            for (RunFinding f : findings) {
                if (f.ruleType() == seeded.ruleType() && f.channelId() == seeded.channelId()) {
                    match = f;
                    break;
                }
            }

            boolean ok = match != null;
            if (ok) {
                Set<Integer> expected = new HashSet<>(seeded.triggeringSequences());
                Set<Integer> actual = new HashSet<>(match.triggeringSequences());
                ok = expected.equals(actual);
            }
            System.out.println(seeded.runId() + " " + seeded.ruleType() + " " + seeded.channelId()
                    + " -> " + (ok ? "CAUGHT exact match" : "MISSED or mismatched triggering set"));
            assertThat(match).as("expected finding for %s on %s/%s", seeded.ruleType(), seeded.runId(), seeded.channelId()).isNotNull();
            assertThat(new HashSet<>(match.triggeringSequences()))
                    .as("triggering sequences for %s on %s/%s", seeded.ruleType(), seeded.runId(), seeded.channelId())
                    .isEqualTo(new HashSet<>(seeded.triggeringSequences()));
            if (ok) {
                caught++;
            }
        }

        System.out.println("seeded faults caught with exact triggering samples: " + caught + " / 40");
        assertThat(caught).isEqualTo(40);
    }
}
