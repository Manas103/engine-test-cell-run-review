"""Independent Python reference oracle for the run-review rule set.

Reimplements the eight named redline and instrumentation-validity rules
from the spec (com.manas.enginetestcell.rules.RedlineInstrumentLimits /
RunReviewEngine) as a second, independent implementation: it does not
import or call any Java code, and its control flow is deliberately shaped
differently from the Java engine (channel-major dict comprehensions and a
single generic sustained-run scanner, rather than the Java engine's
per-channel grouped pass). It reads the exact same run JSON the Java
engine reads and writes (com.manas.enginetestcell.io.RunJsonIo), so the two
can be diffed exactly over the same input by
ReferenceOracleDiffTest.

CLI usage:
    python oracle/reference_oracle.py analyze run.json
    python oracle/reference_oracle.py analyze-batch --dir <runs_dir> --out results.json
"""

from __future__ import annotations

import argparse
import json
from datetime import datetime
from pathlib import Path

# Mirrors com.manas.enginetestcell.rules.RedlineInstrumentLimits exactly;
# an independent transcription of the same spec, not a shared constant
# with the Java code.
LIMITS = {
    "N1_PCT": dict(safe_min=0, safe_max=112, redline_rule="OVERSPEED", redline_upper=True,
                   redline_threshold=104.0, rate_spike_threshold=6.0,
                   dropout_threshold_seconds=8, sustained_hold_count=3, flatline_hold_count=12),
    "N2_PCT": dict(safe_min=0, safe_max=112, redline_rule=None, redline_upper=True,
                   redline_threshold=None, rate_spike_threshold=6.0,
                   dropout_threshold_seconds=8, sustained_hold_count=3, flatline_hold_count=12),
    "EGT_C": dict(safe_min=-40, safe_max=1100, redline_rule="EGT_OVER_REDLINE", redline_upper=True,
                  redline_threshold=950.0, rate_spike_threshold=60.0,
                  dropout_threshold_seconds=8, sustained_hold_count=5, flatline_hold_count=12),
    "FUEL_FLOW_PPH": dict(safe_min=0, safe_max=3000, redline_rule=None, redline_upper=True,
                           redline_threshold=None, rate_spike_threshold=150.0,
                           dropout_threshold_seconds=8, sustained_hold_count=3, flatline_hold_count=12),
    "OIL_PRESSURE_PSI": dict(safe_min=0, safe_max=120, redline_rule="OIL_PRESSURE_UNDER_MINIMUM", redline_upper=False,
                              redline_threshold=35.0, rate_spike_threshold=20.0,
                              dropout_threshold_seconds=8, sustained_hold_count=5, flatline_hold_count=12),
    "OIL_TEMP_C": dict(safe_min=-40, safe_max=180, redline_rule=None, redline_upper=True,
                        redline_threshold=None, rate_spike_threshold=12.0,
                        dropout_threshold_seconds=8, sustained_hold_count=3, flatline_hold_count=12),
    "VIBRATION_IPS": dict(safe_min=0, safe_max=2.0, redline_rule="VIBRATION_OVER_LIMIT", redline_upper=True,
                           redline_threshold=0.7, rate_spike_threshold=0.25,
                           dropout_threshold_seconds=8, sustained_hold_count=5, flatline_hold_count=12),
    "THRUST_LBF": dict(safe_min=0, safe_max=25000, redline_rule=None, redline_upper=True,
                        redline_threshold=None, rate_spike_threshold=1200.0,
                        dropout_threshold_seconds=8, sustained_hold_count=3, flatline_hold_count=12),
}


def _parse_ts(ts: str) -> datetime:
    return datetime.fromisoformat(ts.replace("Z", "+00:00"))


def _sustained_runs(timeline: list[dict], predicate) -> list[list[dict]]:
    """Every maximal contiguous run of samples satisfying predicate."""
    runs = []
    current: list[dict] = []
    for sample in timeline:
        if predicate(sample["value"]):
            current.append(sample)
        else:
            if current:
                runs.append(current)
            current = []
    if current:
        runs.append(current)
    return runs


def analyze_channel(channel_id: str, timeline: list[dict]) -> list[dict]:
    """timeline: samples for one channel, already sorted by sequence."""
    limits = LIMITS[channel_id]
    findings = []

    # OUT_OF_RANGE_VALUE: sustained run outside the physical range.
    for run in _sustained_runs(timeline, lambda v: v < limits["safe_min"] or v > limits["safe_max"]):
        if len(run) >= limits["sustained_hold_count"]:
            findings.append({
                "rule": "OUT_OF_RANGE_VALUE",
                "channel_id": channel_id,
                "triggering_sequences": [s["sequence"] for s in run],
                "description": f"{len(run)} consecutive samples outside the physically valid range "
                                f"[{limits['safe_min']}, {limits['safe_max']}]",
            })

    # Named redline rule, if this channel carries one.
    if limits["redline_rule"] is not None:
        threshold = limits["redline_threshold"]
        if limits["redline_upper"]:
            pred = lambda v: v > threshold
        else:
            pred = lambda v: v < threshold
        for run in _sustained_runs(timeline, pred):
            if len(run) >= limits["sustained_hold_count"]:
                findings.append({
                    "rule": limits["redline_rule"],
                    "channel_id": channel_id,
                    "triggering_sequences": [s["sequence"] for s in run],
                    "description": f"{len(run)} consecutive samples "
                                    f"{'above' if limits['redline_upper'] else 'below'} the redline of {threshold}",
                })

    # STUCK_SENSOR_FLATLINE: sustained run of identical consecutive values.
    i = 0
    n = len(timeline)
    while i < n:
        j = i + 1
        while j < n and timeline[j]["value"] == timeline[i]["value"]:
            j += 1
        run_len = j - i
        if run_len >= limits["flatline_hold_count"]:
            findings.append({
                "rule": "STUCK_SENSOR_FLATLINE",
                "channel_id": channel_id,
                "triggering_sequences": [timeline[k]["sequence"] for k in range(i, j)],
                "description": f"{run_len} consecutive samples with an identical value (flatlined channel)",
            })
        i = j

    # DROPOUT_GAP and RATE_OF_CHANGE_SPIKE: one pass over consecutive pairs.
    for a, b in zip(timeline, timeline[1:]):
        gap_seconds = (_parse_ts(b["timestamp"]) - _parse_ts(a["timestamp"])).total_seconds()
        if gap_seconds > limits["dropout_threshold_seconds"]:
            findings.append({
                "rule": "DROPOUT_GAP",
                "channel_id": channel_id,
                "triggering_sequences": [a["sequence"], b["sequence"]],
                "description": f"gap of {gap_seconds:.0f}s between consecutive samples exceeds the "
                                f"{limits['dropout_threshold_seconds']}s dropout threshold",
            })
        delta = abs(b["value"] - a["value"])
        if delta > limits["rate_spike_threshold"]:
            findings.append({
                "rule": "RATE_OF_CHANGE_SPIKE",
                "channel_id": channel_id,
                "triggering_sequences": [a["sequence"], b["sequence"]],
                "description": f"single-sample change of {delta} exceeds the rate-of-change threshold "
                                f"of {limits['rate_spike_threshold']}",
            })

    return findings


def analyze_run(run: dict) -> dict:
    by_channel: dict[str, list[dict]] = {}
    for sample in run["samples"]:
        by_channel.setdefault(sample["channel_id"], []).append(sample)

    findings = []
    for channel_id, samples in by_channel.items():
        timeline = sorted(samples, key=lambda s: s["sequence"])
        findings.extend(analyze_channel(channel_id, timeline))

    return {"run_id": run["run_id"], "findings": findings}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)

    p_analyze = sub.add_parser("analyze", help="analyze a single run JSON file, print findings JSON to stdout")
    p_analyze.add_argument("run_file", type=Path)

    p_batch = sub.add_parser("analyze-batch", help="analyze every run JSON file in a directory")
    p_batch.add_argument("--dir", type=Path, required=True)
    p_batch.add_argument("--out", type=Path, required=True)

    args = parser.parse_args()

    if args.command == "analyze":
        run = json.loads(args.run_file.read_text(encoding="utf-8"))
        result = analyze_run(run)
        print(json.dumps(result, indent=2))
    elif args.command == "analyze-batch":
        results = []
        for run_file in sorted(args.dir.glob("*.json")):
            run = json.loads(run_file.read_text(encoding="utf-8"))
            results.append(analyze_run(run))
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(json.dumps(results, indent=2), encoding="utf-8")
        print(f"analyzed {len(results)} run(s), wrote results to {args.out}")


if __name__ == "__main__":
    main()
