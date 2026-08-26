import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "sim"))

from reference_oracle import analyze_run, analyze_channel, LIMITS
from generate_run import generate_run


def make_sample(channel_id, sequence, timestamp, value):
    return {"channel_id": channel_id, "sequence": sequence, "timestamp": timestamp, "value": value}


def test_clean_generated_run_produces_no_findings():
    run = generate_run("CLEAN-TEST", seed=99)
    result = analyze_run(run)
    assert result["run_id"] == "CLEAN-TEST"
    assert result["findings"] == []


def test_egt_over_redline_detected_with_exact_triggering_sequences():
    timeline = [make_sample("EGT_C", i, f"2026-06-01T00:00:{i:02d}Z", 500.0) for i in range(10)]
    for i in range(4, 9):
        timeline[i]["value"] = 960.0  # above the 950.0 redline, 5 consecutive samples
    findings = analyze_channel("EGT_C", timeline)
    egt_findings = [f for f in findings if f["rule"] == "EGT_OVER_REDLINE"]
    assert len(egt_findings) == 1
    assert egt_findings[0]["triggering_sequences"] == [4, 5, 6, 7, 8]


def test_oil_pressure_under_minimum_detected():
    timeline = [make_sample("OIL_PRESSURE_PSI", i, f"2026-06-01T00:00:{i:02d}Z", 60.0) for i in range(10)]
    for i in range(3, 8):
        timeline[i]["value"] = 20.0  # below the 35.0 psi minimum
    findings = analyze_channel("OIL_PRESSURE_PSI", timeline)
    matches = [f for f in findings if f["rule"] == "OIL_PRESSURE_UNDER_MINIMUM"]
    assert len(matches) == 1
    assert matches[0]["triggering_sequences"] == [3, 4, 5, 6, 7]


def test_out_of_range_value_detected_on_a_channel_with_no_redline():
    timeline = [make_sample("N2_PCT", i, f"2026-06-01T00:00:{i:02d}Z", 50.0) for i in range(10)]
    for i in range(2, 6):
        timeline[i]["value"] = -10.0  # below safe_min of 0
    findings = analyze_channel("N2_PCT", timeline)
    matches = [f for f in findings if f["rule"] == "OUT_OF_RANGE_VALUE"]
    assert len(matches) == 1
    assert matches[0]["triggering_sequences"] == [2, 3, 4, 5]


def test_stuck_sensor_flatline_detected():
    timeline = [make_sample("OIL_TEMP_C", i, f"2026-06-01T00:00:{i:02d}Z", 70.0 + i * 0.1) for i in range(30)]
    for i in range(5, 20):
        timeline[i]["value"] = 71.0  # frozen for 15 samples, over the flatline_hold_count of 12
    findings = analyze_channel("OIL_TEMP_C", timeline)
    matches = [f for f in findings if f["rule"] == "STUCK_SENSOR_FLATLINE"]
    assert len(matches) == 1
    assert matches[0]["triggering_sequences"] == list(range(5, 20))


def test_dropout_gap_detected_from_a_timestamp_jump():
    timeline = [
        make_sample("FUEL_FLOW_PPH", 0, "2026-06-01T00:00:00Z", 500.0),
        make_sample("FUEL_FLOW_PPH", 1, "2026-06-01T00:00:20Z", 505.0),  # 20s gap, over the 8s threshold
    ]
    findings = analyze_channel("FUEL_FLOW_PPH", timeline)
    matches = [f for f in findings if f["rule"] == "DROPOUT_GAP"]
    assert len(matches) == 1
    assert matches[0]["triggering_sequences"] == [0, 1]


def test_rate_of_change_spike_detected():
    timeline = [
        make_sample("THRUST_LBF", 0, "2026-06-01T00:00:00Z", 5000.0),
        make_sample("THRUST_LBF", 1, "2026-06-01T00:00:01Z", 9000.0),  # delta 4000, over the 1200 threshold
    ]
    findings = analyze_channel("THRUST_LBF", timeline)
    matches = [f for f in findings if f["rule"] == "RATE_OF_CHANGE_SPIKE"]
    assert len(matches) == 1
    assert matches[0]["triggering_sequences"] == [0, 1]


def test_limits_table_covers_every_channel_used_by_the_generator():
    from generate_run import CHANNELS
    assert set(LIMITS.keys()) == set(CHANNELS)
