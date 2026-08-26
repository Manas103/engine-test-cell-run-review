# Run review: SEEDED-0000

1 finding(s) flagged across 7 segment(s).

## Segments

| # | Type | Start seq | End seq | Sample count | Mean N1 |
|---|---|---|---|---|---|
| 1 | STEADY_STATE | 0 | 29 | 30 | 20.00 |
| 2 | TRANSIENT | 30 | 44 | 15 | 43.97 |
| 3 | STEADY_STATE | 45 | 104 | 60 | 65.00 |
| 4 | TRANSIENT | 105 | 119 | 15 | 75.62 |
| 5 | STEADY_STATE | 120 | 179 | 60 | 85.01 |
| 6 | TRANSIENT | 180 | 194 | 15 | 50.31 |
| 7 | STEADY_STATE | 195 | 239 | 45 | 20.04 |

## Findings

| Rule | Channel | Triggering sequences | Description |
|---|---|---|---|
| EGT_OVER_REDLINE | EGT_C | [111, 112, 113, 114, 115, 116, 117, 118, 119, 120, 121, 122, 123] | 13 consecutive samples above the redline of 950.0 |
