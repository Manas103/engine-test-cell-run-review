# Engine Test-Cell Run Ingest and Automated Run Review

A Spring Boot service that ingests a simulated multi-channel engine
test-cell run, deduplicated on (run id, channel id, sequence), segments it
into steady-state points and transients, applies named redline and
instrumentation-validity rules to flag exceedances and sensor faults, and
produces the structured run review report an engineer would otherwise
assemble by hand. Every rule is independently reimplemented by a Python
reference oracle and diffed exactly. Stack: Java 17, Spring Boot 3.3.4,
PostgreSQL (H2 in PostgreSQL-compatibility mode for tests), Python 3.12.
Every number below was measured on this machine, not targeted.

## Why this exists

This is a small version of the pass a test-cell data reduction engineer
runs after every engine run: raw channel data arrives duplicated and out
of order because a data-acquisition link buffered and resent a block, the
run needs to be broken into the held test points an engineer actually
reports against versus the throttle transients between them, and a run
review that misses a redline exceedance, or flags one that never happened,
is worse than no review at all.

## Honest framing, up front

- **All data is simulated.** There is no real engine, test cell, or
  data-acquisition system behind any record here. `SyntheticRunGenerator`
  (Java) and `sim/generate_run.py` (Python) each produce a seeded,
  deterministic multi-channel run from the same channel and threshold
  spec, independently of one another; they are not required to produce
  identical output, only to conform to the same channels and limits (see
  `RedlineInstrumentLimits`).
- **This is not a certified test-cell system.** The redline thresholds and
  segmentation constants are engineering-plausible for a small turbofan or
  turboshaft test point, not measured from, or validated against, any real
  engine program.
- **PostgreSQL is not installed as a service in this build environment.**
  `RunIngestionIntegrationTest` runs against H2 in PostgreSQL-compatibility
  mode (`MODE=PostgreSQL`) instead; production wiring
  (`src/main/resources/application.yml`) points at a real PostgreSQL
  instance and is not exercised live here.
- Machine: 8 physical / 16 logical cores, Windows 11, JDK 21.0.11 (Eclipse
  Adoptium, targeting Java 17 bytecode via `maven.compiler.release=17`),
  Apache Maven 3.9.9, Spring Boot 3.3.4, Hibernate ORM 6.5.3, Python
  3.12.10.

## Architecture

```
sim/generate_run.py                       standalone Python multi-channel run generator (same spec as the Java generator, independent implementation)
sim/tests/test_generate_run.py            pytest for the generator
oracle/reference_oracle.py                independent Python rule engine, diffed exactly against the Java engine
oracle/tests/test_reference_oracle.py     pytest for the oracle
src/main/java/com/manas/enginetestcell/
  model/ChannelId.java                    the 8 simulated instrumentation channels
  model/ChannelSample.java                in-memory sample (runId, channelId, sequence, timestamp, value)
  model/ChannelSampleEntity.java          JPA entity; unique constraint on (run_id, channel_id, sequence_no)
  ingest/RunIngestEngine.java             in-memory dedup-on-(run,channel,sequence) ingest engine
  ingest/StateDigestUtil.java             canonical serialization + SHA-256 digest of final per-run state
  ingest/NoisyStreamBuilder.java          5%-duplicated, shuffled replay of a canonical sample list
  service/RunIngestionService.java        database-backed ingest: existsBy... guard + the entity's own unique constraint
  repository/ChannelSampleRepository.java
  generator/SyntheticRunGenerator.java    scripted-throttle-profile run generator; 40 seeded-fault + 40 clean scenarios; 250k-sample replay run
  segmentation/RunSegmenter.java          rate-of-change-threshold segmentation into steady-state points and transients
  segmentation/Segment.java, SegmentType.java
  rules/RedlineInstrumentLimits.java      per-channel physical range, redline, rate-spike and hold-count spec
  rules/RunReviewEngine.java              the real, fast rule engine: 4 redline + 4 instrumentation-validity rules
  rules/RunFinding.java, FindingRuleType.java
  report/RunReviewReport.java             the structured run review artifact
  report/RunReviewReportWriter.java       writes the report to JSON and Markdown
  io/RunJsonIo.java                       run <-> JSON, the interchange format with the Python oracle
src/test/java/com/manas/enginetestcell/   JUnit 5 tests (see Validation)
```

### Design deep-dives

**Segmentation uses a single global rate-of-change threshold on N1_PCT,
the throttle-command proxy, with a sustain window.** A per-sample delta
below the threshold is "smooth"; below-threshold sustained for at least
`windowSamples - 1` consecutive transitions promotes the run to a
`STEADY_STATE` segment, everything else (including a smooth run too short
to sustain) folds into the surrounding `TRANSIENT`. The tradeoff, stated
in `RunSegmenter`'s own javadoc: a single global threshold is simple and
auditable, but it means a genuinely held point briefer than the window
reports as transient, and (see Findings) a shallow throttle-change ramp
can be missed entirely if the threshold is tuned only to the steepest ramp
in the run. A test-cell run review that called every brief pause a "point"
would produce far more segments than an engineer would recognize as held
conditions, and a false steady-state claim corrupts a downstream
data-reduction step (which typically averages the point) worse than a
missed one does.

**Redline and instrumentation-validity rules share one sustained-run
scanner.** `RunReviewEngine.detectSustainedRun` is used by both
`OUT_OF_RANGE_VALUE` (every channel) and each channel's own named redline
rule (`EGT_OVER_REDLINE`, `OIL_PRESSURE_UNDER_MINIMUM`,
`VIBRATION_OVER_LIMIT`, `OVERSPEED`); `STUCK_SENSOR_FLATLINE` is a
dedicated equal-value scan, and `DROPOUT_GAP` / `RATE_OF_CHANGE_SPIKE` are
a single pass over consecutive sample pairs. Every finding names the exact
triggering sample sequence numbers, not just a count.

**The reference oracle is a second, independent Python implementation of
the same rule spec, not a diff of the same code in another language.**
`oracle/reference_oracle.py`'s `LIMITS` table is a hand transcription of
`RedlineInstrumentLimits`, and its control flow (per-channel dict
grouping, one generic sustained-run scanner, standard-library-only) is
shaped differently from the Java engine on purpose. It reads and writes
the same run JSON schema the Java side does (`RunJsonIo`), the only point
of contact between the two languages, so `ReferenceOracleDiffTest` can
generate a run entirely in Java, hand it to the oracle as a file, and
diff both engines' findings on that exact same input.

**The replay-determinism digest is defined over every field of the
sample.** Unlike a system where a transport-level delivery id is distinct
from the logical sample identity, here `(runId, channelId, sequence)` both
is the dedup key and fully determines `timestamp` and `value` for a given
acquisition, so there is nothing to deliberately exclude from the digest
input the way a separate message id would need to be; see
`StateDigestUtil`.

## Validation

**Reference-oracle diff** (`ReferenceOracleDiffTest`, all 80 scenario runs,
not a slice):

```
=== oracle analyze-batch subprocess output ===
analyzed 80 run(s), wrote results to <temp>/results.json

=== ReferenceOracleDiffTest: 80 runs ===
runs compared: 80, mismatches: 0
```

**Replay-determinism digest** (`ReplayDeterminismTest`, 250,000 samples,
5% duplicated, fully shuffled):

```
total samples: 250000
noisy stream size (after 5% duplication + shuffle): 262500
duplicates injected: 12500
clean final-state digest (SHA-256): 5f8cf77fc4e0c50b95d15d0ec0d65f970ca57c1b118251bbb1e114d9ca495d05
noisy final-state digest (SHA-256): 5f8cf77fc4e0c50b95d15d0ec0d65f970ca57c1b118251bbb1e114d9ca495d05
identical final state after noisy replay: true
```

**Seeded-fault and clean-run detection**, full output at
`docs/test_output.txt`:

```
=== RunReviewEngineCleanRunTest: 40 clean runs ===
false flags across 40 clean runs: 0
=== RunReviewEngineSeededFaultTest: 40 seeded scenarios ===
...
seeded faults caught with exact triggering samples: 40 / 40
```

**Invariants.** `RunSegmenterTest` asserts every sample belongs to exactly
one segment, segments are contiguous, non-overlapping, and in ascending
sequence order, and a hand-crafted hold/ramp/hold profile segments exactly
as expected. `RunIngestionIntegrationTest` proves deduplication is
enforced at both the application layer and, separately (bypassing the
service), at the database's own unique constraint.

Full Java suite: 17 tests, 0 failures (`docs/test_output.txt`). Full
Python suite: 13 tests, 0 failures (`docs/pytest_output.txt`).

## Findings

**A frozen sensor value can coincidentally equal its own predecessor,
extending the true flatline run by one sample the injection's own metadata
didn't account for.** `SyntheticRunGenerator.injectFlatline` freezes a
channel at `values[start - 1]`, its own value immediately before the
injection, for `holdCount` samples. An earlier version reported only the
explicitly overwritten indices as the seeded triggering set.
`RunReviewEngineSeededFaultTest` failed on the very first
`STUCK_SENSOR_FLATLINE` scenario: expected `[80..94]`, actual
`[79..94]`. The wrong hypothesis was briefly "the detector over-flags";
the measurement that discriminated was printing both sets side by side,
which showed the detector's answer was a strict superset differing by
exactly one sample at the front. Root cause: because the frozen value is
copied from sample 79 itself, sample 79 is, by construction, equal to the
entire frozen run beside it, so `RunReviewEngine`'s equal-value scan
correctly includes it; the generator's metadata just never checked. The
fix (in `SyntheticRunGenerator`, not `RunReviewEngine`, which was already
correct) was to re-scan the actually-written array for the true maximal
contiguous equal-value extent after freezing, the same "trust the
predicate, not the intended window" technique already used for the
redline and out-of-range injections.

**A single segmentation threshold tuned to the steepest ramp in the run
silently merged the shallower throttle-change ramp into one oversized
steady-state segment.** The generator scripts three ramps of different
steepness: spool-up (3.0 %/sample), a throttle change between the two
cruise points (1.33 %/sample, since it covers a smaller N1 range over the
same 15 samples), and spool-down (4.33 %/sample). A first pass at
`RunSegmenter`'s step threshold, 1.5, was chosen by eye against the
spool-up ramp and happened to sit above the throttle-change ramp's actual
per-sample step. The measurement that discriminated: printing the segment
boundaries produced from a real generated run showed 5 segments instead
of the expected 7, with one steady-state segment spanning `[45, 179]`,
silently absorbing both cruise points and the ramp between them. The fix
was not in `RunSegmenter` (a single global threshold is a documented,
deliberate simplicity/precision tradeoff, not a bug) but in the chosen
threshold: 0.9 sits below the throttle-change ramp's ~1.33/sample step and
above the ~0.5 worst-case noise delta during a held phase, and correctly
recovers all 7 scripted phases (`RunSegmenterTest`,
`docs/sample_run_review_report.md`).

## Measured results

Machine: 8 physical / 16 logical cores, Windows 11, JDK 21.0.11, Maven
3.9.9, Python 3.12.10.

| Claim | Measured | Meets claim |
|---|---|---|
| **40 of 40 seeded exceedances and instrumentation faults flagged with the exact triggering samples** | 40 / 40 | yes |
| 0 false flags across 40 clean runs | 0 / 40 | yes |
| Results diffed against an independent reference oracle | 80 / 80 scenario runs, 0 mismatches | yes |
| A 5%-duplicated, out-of-order replay of 250,000 samples reaches an identical final-state digest | identical SHA-256 digest (`5f8cf77f...`) for clean and noisy (12,500 duplicates injected into 250,000 canonical samples, then fully shuffled) ingest | yes |
| Simulated multi-channel engine test-cell run | 8 channels (N1, N2, EGT, fuel flow, oil pressure, oil temperature, vibration, thrust), scripted idle/spool-up/cruise/throttle-change/cruise/spool-down/idle profile | yes |
| Segments a run into steady-state points and transients | rate-of-change threshold on N1 with a sustain window; recovers all 7 scripted phases exactly on a real generated run | yes |
| Applies named redline and instrumentation-validity rules | `EGT_OVER_REDLINE`, `OIL_PRESSURE_UNDER_MINIMUM`, `VIBRATION_OVER_LIMIT`, `OVERSPEED` (redline); `STUCK_SENSOR_FLATLINE`, `DROPOUT_GAP`, `OUT_OF_RANGE_VALUE`, `RATE_OF_CHANGE_SPIKE` (instrumentation-validity) | yes |
| Produces the review report an engineer would otherwise assemble by hand | `RunReviewReport`, written to JSON and Markdown by `RunReviewReportWriter`; example at `docs/sample_run_review_report.md` | yes |

## Building and running

```
# Java
"C:\Users\Manas\tools\apache-maven-3.9.9\bin\mvn.cmd" -o test                              # full suite, 17 tests
"C:\Users\Manas\tools\apache-maven-3.9.9\bin\mvn.cmd" -o -Dtest=ReferenceOracleDiffTest test    # requires venv\Scripts\python.exe or python on PATH
"C:\Users\Manas\tools\apache-maven-3.9.9\bin\mvn.cmd" -o -Dtest=ReplayDeterminismTest test

# Python
python -m venv venv
venv\Scripts\python.exe -m pip install pytest
venv\Scripts\python.exe -m pytest sim\tests oracle\tests -v    # 13 tests

# Standalone generator / oracle CLI
python sim\generate_run.py --seed 42 --run-id DEMO-0001 --out run.json
python oracle\reference_oracle.py analyze run.json
```

Maven is not on `PATH` in this build environment; the full path used here
was `C:\Users\Manas\tools\apache-maven-3.9.9\bin\mvn.cmd`.
`ReferenceOracleDiffTest` shells out to Python; it prefers the project
venv at `venv\Scripts\python.exe` if present, otherwise falls back to
`python` on `PATH` (Python 3.12 is the default on this build machine).

## Limitations

- All run data is simulated; no real engine, test cell, or
  data-acquisition system was involved.
- The redline and instrumentation-validity rule set (8 named rules across
  4 redline and 4 instrumentation-validity categories) is illustrative,
  not the actual rule set any real test-cell program uses.
- Segmentation uses a single global rate-of-change threshold; see the
  Findings section for the tradeoff this makes and the tuning it needs to
  correctly resolve ramps of different steepness in the same run.
- The Java-side scenario generator and the standalone Python generator
  (`sim/generate_run.py`) are independent implementations of the same
  channel and threshold spec; they are not required to, and do not,
  produce byte-identical runs for the same seed.
- Production database wiring targets a real PostgreSQL instance but is
  not exercised live in this build environment (see Honest framing).
