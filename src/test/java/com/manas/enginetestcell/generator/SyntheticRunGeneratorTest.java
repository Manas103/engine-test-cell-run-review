package com.manas.enginetestcell.generator;

import com.manas.enginetestcell.generator.SyntheticRunGenerator.GeneratedRun;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.ScenarioCorpus;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.SeededFault;
import com.manas.enginetestcell.model.ChannelId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SyntheticRunGeneratorTest {

    @Test
    void scenarioCorpusHasFortySeededAndFortyCleanRuns() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        ScenarioCorpus corpus = generator.generateScenarioCorpus(2026L);

        assertThat(corpus.seededRuns()).hasSize(40);
        assertThat(corpus.seededFaults()).hasSize(40);
        assertThat(corpus.cleanRuns()).hasSize(40);

        // 8 named rules x 5 scenarios each = 40.
        java.util.Map<String, Long> countByRule = corpus.seededFaults().stream()
                .collect(java.util.stream.Collectors.groupingBy(f -> f.ruleType().name(), java.util.stream.Collectors.counting()));
        assertThat(countByRule).hasSize(8);
        countByRule.values().forEach(count -> assertThat(count).isEqualTo(5));
    }

    @Test
    void everySeededFaultNamesAtLeastOneTriggeringSequence() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        ScenarioCorpus corpus = generator.generateScenarioCorpus(2026L);
        for (SeededFault fault : corpus.seededFaults()) {
            assertThat(fault.triggeringSequences()).as("triggering sequences for %s on %s", fault.ruleType(), fault.runId()).isNotEmpty();
        }
    }

    @Test
    void everyRunCarriesAllEightChannels() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        GeneratedRun run = generator.generateScenarioCorpus(77L).cleanRuns().get(0);
        java.util.Set<ChannelId> channels = new java.util.HashSet<>();
        run.samples().forEach(s -> channels.add(s.channelId()));
        assertThat(channels).hasSize(ChannelId.values().length);
    }

    @Test
    void replayRunHasTwoHundredFiftyThousandSamples() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        GeneratedRun replay = generator.generateReplayRun(555L);
        assertThat(replay.samples()).hasSize(250_000);
    }

    @Test
    void generationIsDeterministicForAGivenSeed() {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        ScenarioCorpus a = generator.generateScenarioCorpus(42L);
        ScenarioCorpus b = generator.generateScenarioCorpus(42L);
        assertThat(a.seededRuns()).isEqualTo(b.seededRuns());
        assertThat(a.cleanRuns()).isEqualTo(b.cleanRuns());
    }
}
