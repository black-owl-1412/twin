# TECH-91: Same comparison style for both date bounds

ExecutionDates checks the lower bound with isBefore and the upper bound with isAfter. Use
isBefore for both so the condition reads consistently. Refactoring, no behaviour change.
