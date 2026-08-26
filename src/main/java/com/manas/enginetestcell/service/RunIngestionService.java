package com.manas.enginetestcell.service;

import com.manas.enginetestcell.model.ChannelSample;
import com.manas.enginetestcell.model.ChannelSampleEntity;
import com.manas.enginetestcell.repository.ChannelSampleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The database-backed ingest path. Deduplication has two layers here on
 * purpose: an {@code existsByRunIdAndChannelIdAndSequence} check saves a
 * doomed insert in the common case, and {@code ChannelSampleEntity}'s
 * unique constraint on {@code (run_id, channel_id, sequence_no)} is the
 * real guarantee that survives even if the application-level check above
 * it raced and lost, the same shape used by this portfolio's other
 * exactly-once ingestion services (see
 * {@code field-test-telemetry-reliability} and
 * {@code securities-settlement-matching}).
 *
 * <p>The in-memory {@link com.manas.enginetestcell.ingest.RunIngestEngine}
 * used for the 250,000-sample replay-determinism measurement has no JPA
 * dependency and is not wired through this service; it is unit-testable
 * and fast without a database, matching this portfolio's precedent of
 * keeping the measured engine pure and the persistence path a thin adapter
 * around it.
 */
@Service
public class RunIngestionService {

    private static final Logger log = LoggerFactory.getLogger(RunIngestionService.class);

    private final ChannelSampleRepository repository;

    public RunIngestionService(ChannelSampleRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public IngestOutcome ingest(ChannelSample sample) {
        if (repository.existsByRunIdAndChannelIdAndSequence(sample.runId(), sample.channelId(), sample.sequence())) {
            return IngestOutcome.duplicate(sample.runId());
        }
        try {
            repository.save(new ChannelSampleEntity(sample.runId(), sample.channelId(), sample.sequence(),
                    sample.timestamp(), sample.value()));
            return IngestOutcome.accepted(sample.runId());
        } catch (DataIntegrityViolationException e) {
            // Lost a race against a concurrent insert of the same
            // (run_id, channel_id, sequence_no); the unique constraint, not
            // this catch block, is the guarantee.
            log.debug("duplicate sample rejected at the constraint: {}/{}/{}",
                    sample.runId(), sample.channelId(), sample.sequence());
            return IngestOutcome.duplicate(sample.runId());
        }
    }
}
