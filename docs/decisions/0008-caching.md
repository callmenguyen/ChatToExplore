# 0008. Caching: Redis cache-aside and IndexedDB, both keyed by dataset version

- Status: Accepted (approved by owner, 2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
Figure data is read-only and small; MySQL alone is fast enough for one instance. Redis is justified as a
shared cache for multiple `web` replicas and for caching expensive web-search results. The client cache
must not go stale when editing is unlocked later.

## Decision
- Redis (Jedis + pool), cache-aside, keys `figures:v{version}:…`, TTL from config. A dataset version bump
  makes old keys unreachable (they expire by TTL); no manual invalidation.
- Web-search results cached by normalized query with their own TTL.
- Redis unavailable → read MySQL and log a warning (intentional, documented in CLAUDE.md; real data, not a placeholder).
- Browser: IndexedDB stores chunks and details per dataset version; a version mismatch clears it.
- No pagination UI: keyset cursor `(anchor_year, id)` with infinite scroll.

## Rejected
- Offset pagination / page numbers (owner: infinite scroll only; offsets also skip/duplicate on data change).
- Event-based invalidation (pub/sub): unnecessary while data is read-only.

## Consequences
- Revisit when: user edits are enabled (version bump per approved edit may be too coarse → per-record versions).
