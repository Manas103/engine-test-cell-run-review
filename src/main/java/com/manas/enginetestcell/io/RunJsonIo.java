package com.manas.enginetestcell.io;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.manas.enginetestcell.generator.SyntheticRunGenerator.GeneratedRun;
import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.model.ChannelSample;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes a run as JSON, the interchange format between the Java
 * engine and the independent Python reference oracle
 * ({@code oracle/reference_oracle.py}). This is deliberately the only
 * point of contact between the two languages: the Java engine writes a run
 * it generated to a JSON file, the oracle CLI reads that same file and
 * computes its own findings independently, and
 * {@code ReferenceOracleDiffTest} diffs the two.
 *
 * <p>Schema (one file per run):
 * <pre>
 * {
 *   "run_id": "SEEDED-0007",
 *   "samples": [
 *     {"channel_id": "EGT_C", "sequence": 0, "timestamp": "2026-06-01T00:00:00Z", "value": 431.2},
 *     ...
 *   ]
 * }
 * </pre>
 */
public final class RunJsonIo {

    // WRITE_DATES_AS_TIMESTAMPS is disabled so Instant serializes as an
    // ISO-8601 string ("2026-06-01T00:00:00Z"), the format both the
    // Python generator and the Python reference oracle read; the default
    // (epoch-seconds-as-a-float) is not what either of them expects.
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public record SampleDto(String channel_id, int sequence, Instant timestamp, double value) {
    }

    public record RunDto(String run_id, List<SampleDto> samples) {
    }

    public static void write(GeneratedRun run, Path outFile) {
        List<SampleDto> dtos = new ArrayList<>(run.samples().size());
        for (ChannelSample s : run.samples()) {
            dtos.add(new SampleDto(s.channelId().name(), s.sequence(), s.timestamp(), s.value()));
        }
        RunDto dto = new RunDto(run.runId(), dtos);
        try {
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(outFile.toFile(), dto);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write run JSON: " + outFile, e);
        }
    }

    public static List<ChannelSample> read(Path inFile) {
        try {
            RunDto dto = MAPPER.readValue(inFile.toFile(), RunDto.class);
            List<ChannelSample> samples = new ArrayList<>(dto.samples().size());
            for (SampleDto s : dto.samples()) {
                samples.add(new ChannelSample(dto.run_id(), ChannelId.valueOf(s.channel_id()), s.sequence(), s.timestamp(), s.value()));
            }
            return samples;
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read run JSON: " + inFile, e);
        }
    }
}
