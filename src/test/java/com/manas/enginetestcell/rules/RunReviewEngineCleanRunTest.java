package com.manas.enginetestcell.rules;

import com.manas.enginetestcell.generator.SyntheticRunGenerator;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.GeneratedRun;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.ScenarioCorpus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Claim: "0 false flags across 40 clean runs". Each of the 40 clean runs
 * carries no seeded fault at all; this test asserts {@link RunReviewEngine}
 * produces zero findings on every one of them.
 *
 * <p>Raw counts are printed to stdout; {@code mvn -q -o test
 * -Dtest=RunReviewEngineCleanRunTest} output is committed at
 * {@code docs/test_output.txt}.
 */
class RunReviewEngineCleanRunTest {

    @Test
    void zeroFalseFlagsAcrossFortyCleanRuns() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        ScenarioCorpus corpus = generator.generateScenarioCorpus(2026L);
        assertThat(corpus.cleanRuns()).hasSize(40);

        RunReviewEngine engine = new RunReviewEngine();
        int falseFlags = 0;
        System.out.println("=== RunReviewEngineCleanRunTest: 40 clean runs ===");
        for (GeneratedRun run : corpus.cleanRuns()) {
            List<RunFinding> findings = engine.review(run.samples());
            if (!findings.isEmpty()) {
                for (RunFinding f : findings) {
                    System.out.println("  UNEXPECTED on " + run.runId() + ": " + f);
                }
            }
            falseFlags += findings.size();
        }

        System.out.println("false flags across 40 clean runs: " + falseFlags);
        assertThat(falseFlags).isEqualTo(0);
    }
}
