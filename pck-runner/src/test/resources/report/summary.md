# Summary

## reference-postgres-r1, run 20261201T120000Z

| Scenario | n | Events | Rate | 95% interval | Statuses | Verdict |
| --- | ---: | ---: | ---: | --- | --- | --- |
| C0 | 2 | 0 | 0.000% | < 100.000% | 201 ×2 | Holds: 2/2 trials executed exactly once with zero drift |
| F1-S3 | 2 | 1 | 50.000% | 9.453% – 90.547% | 201 ×2, timeout ×2 | Holds: 1/2 trials show a duplicate |
| F1-S1 | 2 | 0 | 0.000% | < 100.000% | 201 ×6 | Holds: 2/2 trials executed at most once |
| F1-S2 | 3 | 1 | 33.333% | 6.149% – 79.234% | 201 ×2, 425 ×4, timeout ×3 | Refuted: 2/3 trials executed at most once with a definitive answer; first exception: intent 00000000-0000-4000-8000-000000000008, executions 1, drift 0.00 EUR, answer none, seed 18 |

## reference-postgres-r1, run 20261201T130000Z

| Scenario | n | Events | Rate | 95% interval | Statuses | Verdict |
| --- | ---: | ---: | ---: | --- | --- | --- |
| C0 | 1 | 1 | 100.000% | 20.655% – 100.000% | 201 ×1 | Void: 0/1 trials executed exactly once with zero drift; first exception: intent 00000000-0000-4000-8000-000000000010, executions 2, drift 2.00 EUR, answer 19 ms, seed 20 |
| F1-S3 | 1 | 1 | 100.000% | 20.655% – 100.000% | 201 ×1, timeout ×1 | Holds: 1/1 trials show a duplicate |
| F1-S1 | 1 | 0 | 0.000% | < 100.000% | 201 ×3 | Void: controls failed: C0 failed |

## reference-postgres-r1, run 20261201T140000Z

| Scenario | n | Events | Rate | 95% interval | Statuses | Verdict |
| --- | ---: | ---: | ---: | --- | --- | --- |
| F1-S1 | 1 | 0 | 0.000% | < 100.000% | 201 ×3 | Void: controls failed: C0 missing, F1-S3 missing |
