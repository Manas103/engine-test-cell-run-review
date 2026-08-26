package com.manas.enginetestcell.ingest;

import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.model.ChannelSample;
import com.manas.enginetestcell.model.ChannelSampleEntity;
import com.manas.enginetestcell.repository.ChannelSampleRepository;
import com.manas.enginetestcell.service.IngestOutcome;
import com.manas.enginetestcell.service.RunIngestionService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Proves deduplication by (run_id, channel_id, sequence) is enforced at
 * both the application layer (RunIngestionService's existsBy... guard) and
 * the database layer (ChannelSampleEntity's unique constraint), against a
 * real H2-in-PostgreSQL-compatibility-mode database; see the README's
 * honest framing section for why H2 stands in for PostgreSQL here.
 */
@SpringBootTest
class RunIngestionIntegrationTest {

    @Autowired
    private RunIngestionService service;

    @Autowired
    private ChannelSampleRepository repository;

    @Test
    void secondIngestOfTheSameKeyIsRejectedAsADuplicateAtTheApplicationLayer() {
        ChannelSample sample = new ChannelSample("ITEST-RUN-1", ChannelId.EGT_C, 0, Instant.now(), 500.0);

        IngestOutcome first = service.ingest(sample);
        IngestOutcome second = service.ingest(sample);

        assertThat(first.accepted()).isTrue();
        assertThat(second.accepted()).isFalse();
        assertThat(repository.countByRunId("ITEST-RUN-1")).isEqualTo(1);
    }

    @Test
    void theUniqueConstraintItselfRejectsADuplicateRowEvenBypassingTheServiceGuard() {
        ChannelSampleEntity original = new ChannelSampleEntity("ITEST-RUN-2", ChannelId.OIL_PRESSURE_PSI, 5, Instant.now(), 60.0);
        repository.saveAndFlush(original);

        ChannelSampleEntity duplicate = new ChannelSampleEntity("ITEST-RUN-2", ChannelId.OIL_PRESSURE_PSI, 5, Instant.now(), 61.0);

        assertThatThrownBy(() -> repository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void differentChannelOrSequenceOnTheSameRunIsNotADuplicate() {
        ChannelSample a = new ChannelSample("ITEST-RUN-3", ChannelId.N1_PCT, 0, Instant.now(), 20.0);
        ChannelSample b = new ChannelSample("ITEST-RUN-3", ChannelId.N1_PCT, 1, Instant.now(), 20.5);
        ChannelSample c = new ChannelSample("ITEST-RUN-3", ChannelId.N2_PCT, 0, Instant.now(), 25.0);

        assertThat(service.ingest(a).accepted()).isTrue();
        assertThat(service.ingest(b).accepted()).isTrue();
        assertThat(service.ingest(c).accepted()).isTrue();
        assertThat(repository.countByRunId("ITEST-RUN-3")).isEqualTo(3);
    }
}
