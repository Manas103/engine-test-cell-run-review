package com.manas.enginetestcell.report;

import com.manas.enginetestcell.rules.RunFinding;
import com.manas.enginetestcell.segmentation.Segment;

import java.util.List;

/**
 * The structured artifact an engineer would otherwise assemble by hand
 * after a test-cell run: the run's identity, how it segments into
 * steady-state points and transients, every flagged exceedance or
 * instrumentation fault naming its rule and exact triggering sample(s),
 * and a clean summary line when there is nothing to flag. Serialized to
 * both JSON and Markdown by {@link RunReviewReportWriter}.
 */
public record RunReviewReport(
        String runId,
        List<Segment> segments,
        List<RunFinding> findings,
        String summary
) {
    public static RunReviewReport of(String runId, List<Segment> segments, List<RunFinding> findings) {
        String summary = findings.isEmpty()
                ? "Clean run: no redline exceedances or instrumentation faults flagged across "
                    + segments.size() + " segment(s)."
                : findings.size() + " finding(s) flagged across " + segments.size() + " segment(s).";
        return new RunReviewReport(runId, segments, findings, summary);
    }
}
