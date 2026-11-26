# Progress

Last updated: 2026-11-26

## Current milestone
**M0 — Plan**: documents written, waiting for owner review. Next: **M1 — Backend foundation and auth**.

## Completed
- 2026-11-26 — M0: architecture/ADRs, data model + ER diagrams, business rules + state machines, API contract
  outline, milestone checklist, README skeleton, `.gitignore`, `git init` (no commits yet).

## Remaining
See [docs/05-milestones.md](docs/05-milestones.md) for the full checklist (M1–M8, Phase 2, Phase 3).

## Prerequisites / blockers on the dev machine
| Item | Status | Impact |
|---|---|---|
| JDK 21 | ❌ only JDK 17.0.10 installed | **Blocks M1** (spec requires Java 21). Install e.g. Eclipse Temurin 21 and set `JAVA_HOME`. |
| Docker Desktop | ❌ not installed | Docker Compose can't be run locally; Testcontainers tests run only in CI. Fallback: local PostgreSQL 18 with a dedicated `foodstore_test` database. |
| PostgreSQL | ✅ 18.6 local | Usable for dev and the fallback test profile. |
| Maven 3.9.9, Node 26, Git | ✅ | — |

## Known limitations / decisions pending owner confirmation
- All business values (brand "Desi Pantry", GST rates, seller state/GSTIN, COD limits, delivery fees, pincodes,
  return policy, FSSAI details) are **placeholders** — see [docs/03 §8](docs/03-business-rules-and-states.md#8-open-business-questions-placeholders-until-confirmed-).
- Tax rules and food labelling requirements must be verified by a qualified adviser.
- No provider accounts yet: Razorpay test mode (needs test keys from the owner) and mock adapters for everything else.
- Rate limiting is in-memory (single instance only) until Redis is added.
