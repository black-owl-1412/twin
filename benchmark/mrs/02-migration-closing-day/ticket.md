# OPS-97: No execution on 14 April 2026 (core banking migration)

The core banking system migrates on Tuesday 14 April 2026 and no payments can be executed that day.
Treat it like a TARGET2 closing day: payments requested for that date must be rejected (DT01),
and same-day payments received after the cut-off on 13 April move to 15 April.
