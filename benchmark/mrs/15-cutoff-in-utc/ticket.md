# TECH-85: Handle timestamps in UTC

Our servers and database all run in UTC, and mixing zones in the code has caused confusion.
Work with UTC timestamps in ExecutionDates instead of converting them.
