package com.manas.enginetestcell.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * The persisted form of a {@link ChannelSample}. The unique constraint on
 * {@code (run_id, channel_id, sequence)} is the real, database-enforced
 * half of "deduplicated by (run_id, channel_id, sequence)": even if the
 * application-level check in
 * {@link com.manas.enginetestcell.service.RunIngestionService} were ever
 * wrong, a second row for an already-seen triple cannot exist at the
 * database layer.
 */
@Entity
@Table(name = "channel_sample",
        uniqueConstraints = @UniqueConstraint(name = "uq_channel_sample_run_channel_seq",
                columnNames = {"run_id", "channel_id", "sequence_no"}),
        indexes = @Index(name = "ix_channel_sample_run_channel_ts",
                columnList = "run_id,channel_id,recorded_at"))
public class ChannelSampleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, length = 32)
    private String runId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel_id", nullable = false, length = 32)
    private ChannelId channelId;

    // Named sequence_no, not sequence: PostgreSQL and H2 in
    // PostgreSQL-compatibility mode both treat SEQUENCE as a reserved word
    // for schema-object DDL, and the field-test-telemetry-reliability repo
    // in this portfolio already hit exactly this class of bug once with a
    // column named "value"; naming it defensively here avoids repeating it.
    @Column(name = "sequence_no", nullable = false)
    private int sequence;

    @Column(name = "recorded_at", nullable = false)
    private Instant timestamp;

    @Column(name = "channel_value", nullable = false)
    private double value;

    protected ChannelSampleEntity() {
        // JPA
    }

    public ChannelSampleEntity(String runId, ChannelId channelId, int sequence, Instant timestamp, double value) {
        this.runId = runId;
        this.channelId = channelId;
        this.sequence = sequence;
        this.timestamp = timestamp;
        this.value = value;
    }

    public Long getId() {
        return id;
    }

    public String getRunId() {
        return runId;
    }

    public ChannelId getChannelId() {
        return channelId;
    }

    public int getSequence() {
        return sequence;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public double getValue() {
        return value;
    }
}
