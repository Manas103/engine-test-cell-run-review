package com.manas.enginetestcell.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manas.enginetestcell.generator.SyntheticRunGenerator;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.GeneratedRun;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.ScenarioCorpus;
import com.manas.enginetestcell.io.RunJsonIo;
import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.rules.RunFinding;
import com.manas.enginetestcell.rules.RunReviewEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Claim: "results diffed against an independent reference oracle". Writes
 * every run in the 80-run scenario corpus (40 seeded + 40 clean) out as
 * JSON, shells out once to the independent Python reference oracle
 * ({@code oracle/reference_oracle.py analyze-batch}), and diffs the
 * oracle's findings against {@link RunReviewEngine}'s findings for every
 * single run, exactly (rule, channel, sorted triggering sequence set),
 * not a sample slice.
 *
 * <p>Requires a Python interpreter; prefers the project venv at
 * {@code venv/Scripts/python.exe} (Windows) if present, otherwise falls
 * back to {@code python} on PATH (Python 3.12 is the default on this
 * build machine; see the README).
 *
 * <p>Raw output is committed at {@code docs/oracle_diff_output.txt}.
 */
class ReferenceOracleDiffTest {

    @Test
    void javaEngineAgreesExactlyWithTheIndependentPythonOracleAcrossAllEightyScenarioRuns(@TempDir Path tempDir) throws IOException, InterruptedException {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        ScenarioCorpus corpus = generator.generateScenarioCorpus(2026L);

        List<GeneratedRun> allRuns = new ArrayList<>();
        allRuns.addAll(corpus.seededRuns());
        allRuns.addAll(corpus.cleanRuns());
        assertThat(allRuns).hasSize(80);

        Path runsDir = tempDir.resolve("runs");
        runsDir.toFile().mkdirs();
        for (GeneratedRun run : allRuns) {
            RunJsonIo.write(run, runsDir.resolve(run.runId() + ".json"));
        }

        Path resultsFile = tempDir.resolve("results.json");
        String python = resolvePython();
        String repoRoot = System.getProperty("user.dir");
        ProcessBuilder pb = new ProcessBuilder(python, repoRoot + "/oracle/reference_oracle.py",
                "analyze-batch", "--dir", runsDir.toString(), "--out", resultsFile.toString());
        pb.redirectErrorStream(true);
        pb.directory(new java.io.File(repoRoot));
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes());
        int exitCode = process.waitFor();
        System.out.println("=== oracle analyze-batch subprocess output ===");
        System.out.println(output);
        assertThat(exitCode).as("oracle analyze-batch exit code; output was: %s", output).isZero();

        ObjectMapper mapper = new ObjectMapper();
        JsonNode results = mapper.readTree(resultsFile.toFile());

        RunReviewEngine engine = new RunReviewEngine();
        int runsCompared = 0;
        int mismatches = 0;
        System.out.println("=== ReferenceOracleDiffTest: " + allRuns.size() + " runs ===");
        for (GeneratedRun run : allRuns) {
            List<RunFinding> javaFindings = engine.review(run.samples());
            Set<String> javaNormalized = normalizeJava(javaFindings);

            JsonNode oracleRunNode = findOracleResult(results, run.runId());
            assertThat(oracleRunNode).as("oracle result for run %s", run.runId()).isNotNull();
            Set<String> oracleNormalized = normalizeOracle(oracleRunNode.get("findings"));

            boolean match = javaNormalized.equals(oracleNormalized);
            if (!match) {
                mismatches++;
                System.out.println("MISMATCH on " + run.runId());
                System.out.println("  java findings:   " + javaNormalized);
                System.out.println("  oracle findings: " + oracleNormalized);
            }
            runsCompared++;
        }

        System.out.println("runs compared: " + runsCompared + ", mismatches: " + mismatches);
        assertThat(mismatches).isEqualTo(0);
    }

    private String resolvePython() {
        String repoRoot = System.getProperty("user.dir");
        Path venvPython = Path.of(repoRoot, "venv", "Scripts", "python.exe");
        if (venvPython.toFile().exists()) {
            return venvPython.toString();
        }
        return "python";
    }

    private JsonNode findOracleResult(JsonNode results, String runId) {
        for (JsonNode node : results) {
            if (node.get("run_id").asText().equals(runId)) {
                return node;
            }
        }
        return null;
    }

    private Set<String> normalizeJava(List<RunFinding> findings) {
        return findings.stream()
                .map(f -> f.ruleType() + "|" + f.channelId() + "|" + f.triggeringSequences().stream().sorted().collect(Collectors.toList()))
                .collect(Collectors.toCollection(HashSet::new));
    }

    private Set<String> normalizeOracle(JsonNode findingsNode) {
        Set<String> out = new HashSet<>();
        for (JsonNode f : findingsNode) {
            List<Integer> sequences = new ArrayList<>();
            for (JsonNode seq : f.get("triggering_sequences")) {
                sequences.add(seq.asInt());
            }
            java.util.Collections.sort(sequences);
            ChannelId channelId = ChannelId.valueOf(f.get("channel_id").asText());
            out.add(f.get("rule").asText() + "|" + channelId + "|" + sequences);
        }
        return out;
    }
}
