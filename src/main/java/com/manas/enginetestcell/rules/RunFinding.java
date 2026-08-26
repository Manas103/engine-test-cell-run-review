package com.manas.enginetestcell.rules;

import com.manas.enginetestcell.model.ChannelId;

import java.util.List;

/**
 * One flagged exceedance or instrumentation fault. {@code triggeringSequences}
 * names the exact channel-local sample sequence numbers that caused the
 * flag (not just a count or a rule name), matching the project's "naming
 * the exact triggering sample(s)" requirement; every test that checks
 * detection asserts against this field, not just the finding count.
 */
public record RunFinding(
        FindingRuleType ruleType,
        String runId,
        ChannelId channelId,
        List<Integer> triggeringSequences,
        String description
) {
}
