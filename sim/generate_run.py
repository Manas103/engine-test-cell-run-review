"""Synthetic multi-channel engine test-cell run generator.

Produces a simulated run for a fictional turbofan/turboshaft test point:
eight instrumentation channels (N1 and N2 spool speed, EGT, fuel flow, oil
pressure, oil temperature, vibration, thrust) sampled once per second
across a scripted throttle profile (idle, spool-up, cruise, throttle
change, cruise, spool-down, idle). There is no real engine, test cell, or
data-acquisition system behind any of it; every value here is synthetic.

This is a standalone Python implementation of the same channel and
threshold spec used by the Java-side generator
(com.manas.enginetestcell.generator.SyntheticRunGenerator); the two are
independent implementations, not one calling the other, and are not
required to produce identical output, only to conform to the same channel
list and physical/redline limits documented in
com.manas.enginetestcell.rules.RedlineInstrumentLimits and mirrored in
oracle/reference_oracle.py's LIMITS table.

CLI usage:
    python sim/generate_run.py --seed 42 --run-id DEMO-0001 --out run.json
"""

from __future__ import annotations

import argparse
import json
import random
from datetime import datetime, timedelta, timezone
from pathlib import Path

CHANNELS = [
    "N1_PCT", "N2_PCT", "EGT_C", "FUEL_FLOW_PPH",
    "OIL_PRESSURE_PSI", "OIL_TEMP_C", "VIBRATION_IPS", "THRUST_LBF",
]

SAMPLES_PER_RUN = 240  # idle 30 + ramp 15 + cruise 60 + ramp 15 + cruise 60 + ramp 15 + idle 45
BASE_TIME = datetime(2026, 6, 1, tzinfo=timezone.utc)

IDLE_N1 = 20.0
CRUISE1_N1 = 65.0
CRUISE2_N1 = 85.0
N1_NOISE = 0.25


def _hold(values: list[float], start: int, length: int, level: float, rng: random.Random) -> int:
    for i in range(start, start + length):
        values[i] = level + (rng.uniform(-1.0, 1.0)) * N1_NOISE
    return start + length


def _ramp(values: list[float], start: int, length: int, frm: float, to: float, rng: random.Random) -> int:
    step = (to - frm) / length
    current = frm
    for i in range(start, start + length):
        current += step
        values[i] = current + (rng.uniform(-1.0, 1.0)) * (N1_NOISE * 0.5)
    return start + length


def build_n1_profile(rng: random.Random) -> list[float]:
    """Idle, ramp to cruise 1, hold, ramp to cruise 2, hold, ramp down, idle."""
    values = [0.0] * SAMPLES_PER_RUN
    i = 0
    i = _hold(values, i, 30, IDLE_N1, rng)
    i = _ramp(values, i, 15, IDLE_N1, CRUISE1_N1, rng)
    i = _hold(values, i, 60, CRUISE1_N1, rng)
    i = _ramp(values, i, 15, CRUISE1_N1, CRUISE2_N1, rng)
    i = _hold(values, i, 60, CRUISE2_N1, rng)
    i = _ramp(values, i, 15, CRUISE2_N1, IDLE_N1, rng)
    _hold(values, i, SAMPLES_PER_RUN - i, IDLE_N1, rng)
    return values


def derive_channel(channel_id: str, n1_profile: list[float], rng: random.Random) -> list[float]:
    """Deterministic-plus-noise derivation of every non-primary channel from
    the N1 profile, tuned to stay well inside both the physical range and
    (where the channel carries one) the redline of a clean run. These
    formulas are chosen independently of, but in the same spirit as, the
    Java-side generator's derive_channel; see the module docstring."""
    values = [0.0] * SAMPLES_PER_RUN
    for i in range(SAMPLES_PER_RUN):
        n1 = n1_profile[i]
        if channel_id == "N1_PCT":
            base, noise = n1, 0.0
        elif channel_id == "N2_PCT":
            base, noise = n1 + 5.0, 0.3
        elif channel_id == "EGT_C":
            base, noise = 300.0 + 6.5 * n1, 3.0
        elif channel_id == "FUEL_FLOW_PPH":
            base, noise = 200.0 + 18.0 * n1, 10.0
        elif channel_id == "OIL_PRESSURE_PSI":
            base, noise = 65.0 + 0.05 * n1, 1.5
        elif channel_id == "OIL_TEMP_C":
            base, noise = 70.0 + 0.15 * n1, 1.0
        elif channel_id == "VIBRATION_IPS":
            base, noise = 0.15 + 0.003 * n1, 0.015
        elif channel_id == "THRUST_LBF":
            base, noise = 500.0 + 180.0 * n1, 30.0
        else:
            raise ValueError(f"unknown channel {channel_id}")
        values[i] = base + rng.uniform(-1.0, 1.0) * noise
    return values


def generate_run(run_id: str, seed: int) -> dict:
    """Generates one clean (no injected fault) multi-channel run and
    returns it in the same JSON schema the Java engine reads and writes
    (see com.manas.enginetestcell.io.RunJsonIo)."""
    rng = random.Random(seed)
    n1_profile = build_n1_profile(rng)
    samples = []
    for channel_id in CHANNELS:
        values = derive_channel(channel_id, n1_profile, rng)
        for i, value in enumerate(values):
            timestamp = (BASE_TIME + timedelta(seconds=i)).isoformat().replace("+00:00", "Z")
            samples.append({
                "channel_id": channel_id,
                "sequence": i,
                "timestamp": timestamp,
                "value": value,
            })
    return {"run_id": run_id, "samples": samples}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--run-id", type=str, default="DEMO-0001")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()

    run = generate_run(args.run_id, args.seed)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with args.out.open("w", encoding="utf-8") as f:
        json.dump(run, f, indent=2)
    print(f"wrote {len(run['samples'])} samples across {len(CHANNELS)} channels to {args.out}")


if __name__ == "__main__":
    main()
