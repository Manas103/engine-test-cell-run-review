package com.manas.enginetestcell.service;

public record IngestOutcome(String runId, boolean accepted) {

    public static IngestOutcome accepted(String runId) {
        return new IngestOutcome(runId, true);
    }

    public static IngestOutcome duplicate(String runId) {
        return new IngestOutcome(runId, false);
    }
}
