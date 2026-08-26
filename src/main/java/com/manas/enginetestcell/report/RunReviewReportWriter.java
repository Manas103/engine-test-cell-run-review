package com.manas.enginetestcell.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manas.enginetestcell.rules.RunFinding;
import com.manas.enginetestcell.segmentation.Segment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes a {@link RunReviewReport} to both JSON and Markdown, the report
 * artifact an engineer would otherwise assemble by hand after a test-cell
 * run. */
public final class RunReviewReportWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public static void writeJson(RunReviewReport report, Path outFile) {
        try {
            Files.createDirectories(outFile.getParent());
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(outFile.toFile(), report);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write run review JSON report: " + outFile, e);
        }
    }

    public static void writeMarkdown(RunReviewReport report, Path outFile) {
        StringBuilder md = new StringBuilder();
        md.append("# Run review: ").append(report.runId()).append("\n\n");
        md.append(report.summary()).append("\n\n");

        md.append("## Segments\n\n");
        md.append("| # | Type | Start seq | End seq | Sample count | Mean N1 |\n");
        md.append("|---|---|---|---|---|---|\n");
        int idx = 1;
        for (Segment s : report.segments()) {
            md.append("| ").append(idx++).append(" | ").append(s.type())
                    .append(" | ").append(s.startSequence())
                    .append(" | ").append(s.endSequence())
                    .append(" | ").append(s.sampleCount())
                    .append(" | ").append(String.format("%.2f", s.meanPrimaryValue()))
                    .append(" |\n");
        }

        md.append("\n## Findings\n\n");
        if (report.findings().isEmpty()) {
            md.append("None.\n");
        } else {
            md.append("| Rule | Channel | Triggering sequences | Description |\n");
            md.append("|---|---|---|---|\n");
            for (RunFinding f : report.findings()) {
                md.append("| ").append(f.ruleType())
                        .append(" | ").append(f.channelId())
                        .append(" | ").append(f.triggeringSequences())
                        .append(" | ").append(f.description())
                        .append(" |\n");
            }
        }

        try {
            Files.createDirectories(outFile.getParent());
            Files.writeString(outFile, md.toString());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write run review Markdown report: " + outFile, e);
        }
    }
}
