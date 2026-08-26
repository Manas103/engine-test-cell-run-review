package com.manas.enginetestcell.report;

import com.manas.enginetestcell.generator.SyntheticRunGenerator;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.GeneratedRun;
import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.rules.RunFinding;
import com.manas.enginetestcell.rules.RunReviewEngine;
import com.manas.enginetestcell.segmentation.RunSegmenter;
import com.manas.enginetestcell.segmentation.Segment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Claim: "produces the review report an engineer would otherwise
 * assemble by hand". Confirms the artifact exists in both JSON and
 * Markdown form and names the run's segments and findings. */
class RunReviewReportWriterTest {

    @Test
    void writesJsonAndMarkdownReportsForASeededFaultRun(@TempDir Path tempDir) throws IOException {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        GeneratedRun run = generator.generateScenarioCorpus(2026L).seededRuns().get(0);

        RunSegmenter segmenter = new RunSegmenter(1.5, 5);
        List<Segment> segments = segmenter.segment(run.channel(ChannelId.N1_PCT));

        RunReviewEngine engine = new RunReviewEngine();
        List<RunFinding> findings = engine.review(run.samples());

        RunReviewReport report = RunReviewReport.of(run.runId(), segments, findings);
        assertThat(report.findings()).isNotEmpty();

        Path jsonFile = tempDir.resolve("report.json");
        Path mdFile = tempDir.resolve("report.md");
        RunReviewReportWriter.writeJson(report, jsonFile);
        RunReviewReportWriter.writeMarkdown(report, mdFile);

        assertThat(jsonFile).exists();
        assertThat(mdFile).exists();
        String json = Files.readString(jsonFile);
        String md = Files.readString(mdFile);
        assertThat(json).contains(run.runId()).contains("triggeringSequences");
        assertThat(md).contains("# Run review: " + run.runId()).contains("## Findings").contains("## Segments");
    }

    @Test
    void cleanRunProducesAReportWithAClearSummaryAndNoFindings() throws IOException {
        SyntheticRunGenerator generator = new SyntheticRunGenerator();
        GeneratedRun run = generator.generateScenarioCorpus(2026L).cleanRuns().get(0);

        RunSegmenter segmenter = new RunSegmenter(1.5, 5);
        List<Segment> segments = segmenter.segment(run.channel(ChannelId.N1_PCT));
        RunReviewEngine engine = new RunReviewEngine();
        List<RunFinding> findings = engine.review(run.samples());

        RunReviewReport report = RunReviewReport.of(run.runId(), segments, findings);
        assertThat(report.findings()).isEmpty();
        assertThat(report.summary()).contains("Clean run");
    }
}
