# 0011. One identity source in web; internal services trust web on the private network

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
Only chat needs login. Internal services are not exposed outside the Compose network.

## Decision
- `web` is the only identity source: `users` table, BCrypt (`spring-security-crypto`), server session.
  Unused JWT dependencies are removed.
- `web` sends the authenticated username in `SUBMIT` frames; `chat-service`, `search-service`,
  `embedding-service` accept frames only on the internal network (no published ports) and do not re-authenticate.

## Consequences
- Lose: a compromised container on the network could impersonate `web`.
- Revisit when: any internal service is exposed or runs on another host (then add mTLS or a shared HMAC on frames).
