package com.manas.enginetestcell.repository;

import com.manas.enginetestcell.model.ChannelId;
import com.manas.enginetestcell.model.ChannelSampleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChannelSampleRepository extends JpaRepository<ChannelSampleEntity, Long> {

    boolean existsByRunIdAndChannelIdAndSequence(String runId, ChannelId channelId, int sequence);

    long countByRunId(String runId);
}
