# TECH-77: Simplify FeeCalculator

Refactoring only, no behaviour change: compute the fee in a single expression instead of
mutating a local variable, so the rule reads in one line.
