# TECH-93: Simplify the control sum check

Replace `compareTo(...) != 0` with `!equals(...)` in PaymentProcessor; it is shorter and reads
better. Refactoring, no behaviour change.
