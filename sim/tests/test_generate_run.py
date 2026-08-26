import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from generate_run import CHANNELS, SAMPLES_PER_RUN, generate_run, build_n1_profile
import random


def test_generate_run_has_all_channels_and_sample_counts():
    run = generate_run("TEST-0001", seed=1)
    assert run["run_id"] == "TEST-0001"
    assert len(run["samples"]) == len(CHANNELS) * SAMPLES_PER_RUN

    by_channel = {}
    for s in run["samples"]:
        by_channel.setdefault(s["channel_id"], []).append(s)
    assert set(by_channel.keys()) == set(CHANNELS)
    for channel_id, samples in by_channel.items():
        assert len(samples) == SAMPLES_PER_RUN
        sequences = sorted(s["sequence"] for s in samples)
        assert sequences == list(range(SAMPLES_PER_RUN))


def test_generate_run_is_deterministic_for_a_given_seed():
    run_a = generate_run("TEST-0002", seed=7)
    run_b = generate_run("TEST-0002", seed=7)
    assert run_a == run_b


def test_different_seeds_produce_different_runs():
    run_a = generate_run("TEST-0003", seed=1)
    run_b = generate_run("TEST-0003", seed=2)
    assert run_a != run_b


def test_n1_profile_has_idle_ramp_cruise_shape():
    rng = random.Random(3)
    profile = build_n1_profile(rng)
    assert len(profile) == SAMPLES_PER_RUN
    # idle phase (first 30 samples) should sit near 20%
    assert all(15.0 <= v <= 25.0 for v in profile[:30])
    # first cruise phase (samples 45-104) should sit near 65%
    assert all(60.0 <= v <= 70.0 for v in profile[45:105])
    # second cruise phase (samples 120-179) should sit near 85%
    assert all(80.0 <= v <= 90.0 for v in profile[120:180])


def test_all_channel_values_stay_within_physically_plausible_bounds():
    run = generate_run("TEST-0004", seed=11)
    bounds = {
        "N1_PCT": (-5, 115), "N2_PCT": (-5, 115), "EGT_C": (-50, 1000),
        "FUEL_FLOW_PPH": (0, 2500), "OIL_PRESSURE_PSI": (0, 100),
        "OIL_TEMP_C": (0, 150), "VIBRATION_IPS": (0, 1.0), "THRUST_LBF": (0, 20000),
    }
    for s in run["samples"]:
        lo, hi = bounds[s["channel_id"]]
        assert lo <= s["value"] <= hi, f"{s['channel_id']} sample {s['sequence']} = {s['value']} out of expected clean-run bounds"
