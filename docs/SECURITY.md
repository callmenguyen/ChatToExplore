# Security notes — ChatToExplore

## Measures (target state; see `docs/modules/Platform.md` §4 and ADR 0011)
- Authentication: `web` only — users table, BCrypt hashes, server session cookie (`HttpOnly`, `SameSite=Lax`). No tokens in localStorage.
- Authorization: figures are read-only for everyone; every figure write endpoint returns 403 `feature_locked`.
  Chat history is filtered by the session's username server-side. WebSocket handshake checks session and `Origin`.
- Internal services listen only on the Compose network (no published ports) and trust `web` (ADR 0011).
- DB least privilege: `chat_ro` has SELECT on figure tables only.
- Input: server-side validation for accounts and API parameters; TCP frames bounded by a max size.
- Output: every Markdown render goes through DOMPurify; user text is escaped.
- Secrets: only in `.env` (git-ignored); `.env.example` lists keys without values.

## Known issues
- **Leaked credential:** a MySQL password was committed in `src/main/java/config/DatabaseManager.java` (public history).
  Treated as compromised; it must not be reused anywhere. History rewrite is optional and requires a force-push (owner decision).
- Current (pre-refactor) code stores passwords in plaintext and renders unsanitized Markdown; fixed by the Platform/Chat issues.

## Dependency audit
- Commands: `mvn org.owasp:dependency-check-maven:check` (advisory) and `uvx pip-audit` per Python package, once those services exist.
  Last run: not yet.

## Not yet audited
- Rate limiting of login and chat; production TLS termination; Redis/MySQL network hardening beyond Compose defaults.
