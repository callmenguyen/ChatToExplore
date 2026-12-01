# Plan: ChatToExplore refactor (milestones 0.1.0 Timeline, 0.2.0 Chatbot)

## Goal
Deliver the approved spec (`docs/RequirementsOutline.md`, `docs/modules/`) issue by issue. GitHub issues #10–#27 are
the backlog; this file tracks only which tasks are delegated to agy and their verification status.

## Architecture decisions
Fixed by ADRs in `docs/decisions/` (summary in `CLAUDE.md`). agy must not change them; if a task seems to need it, stop and report.

## Tasks
| # | Task | Issue | Implementer | Verified by | Status |
|---|------|-------|-------------|-------------|--------|
| 00 | Restructure repo (git moves, cross-module) | #10 | claude (not delegable: cross-module + git) | claude | passed (PR #28) |
| 01 | Dataset crawler package | #13 | agy | claude | passed (Claude follow-ups: config, retries) |
| 02 | CTE1 protocol libraries (Java + Python) | #12 | agy | claude | passed |
| 03 | Config loader libraries (Java + Python) | #11 | agy | claude | passed |
| 04 | embedding-service (bge-m3 over CTE1) | #16 | agy | claude | passed |
| 05 | Seeder (idempotent load + embeddings) | #17 | claude (agy quota exhausted) | claude | passed |

## Report template (for agy)
### What I did
### Files changed
### Checks I ran
For each: the exact command, exit code, and the last ~30 lines of raw output.
### What I'm NOT sure about
### Tests I believe are wrong (if any, with reasoning)
### Blocked on (if any)
