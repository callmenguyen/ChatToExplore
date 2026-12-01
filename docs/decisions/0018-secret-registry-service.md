# 0018. secret-registry-service holds every secret; .env is gone

- Status: Accepted (approved by owner, 2026-12-02)
- Date: 2026-12-02 · Decision maker: project owner
- Amends: [0003](0003-services-and-repo-layout.md) (new service, Go), [0005](0005-llm-access-and-react.md)
  (LLM URL and key are read at runtime), [0011](0011-identity-and-service-trust.md) (per-key readers),
  [0013](0013-configuration.md) (secrets no longer in `.env`)

## Context
Secrets lived in `.env`, written by `scripts/setup-env.sh`. Passwords are fixed at deploy time, but the LLM URL
and API keys change after deployment, and editing `.env` means restarting services by hand. The owner asked
for one service that owns all secrets, generates what it can, has no initial values for the rest, and is the
only place other services read secrets from; a service whose secret is missing must log a clear error.

## Decision
- **secret-registry-service** (Go, `services/secret-registry-service`) serves `REGISTRY_GET {key}` →
  `REGISTRY_VALUE {key, value|nil, updatedAt|nil}` over CTE1 (`docs/protocol.md`). It never writes.
- Keys and rules live in `config.json` `secretRegistry.keys`: `kind` (password/url/token), `secret`,
  `generate`, `readers`. Passwords (`generate: true`) are 32 random bytes as hex, created by
  `secret-registry init` (the `secret-registry-init` container, on every `up`, only when missing). The LLM URL
  and keys have no value until the owner sets them with `scripts/registry.sh set KEY`.
- Storage: one AES-256-GCM file (`CTER` header as AAD, random nonce per write, atomic rename, 0600) in volume
  `secret-registry-data`; the master key is a 0600 file in a separate volume `secret-registry-key`, created by
  `init`. The server mounts both read-only; only `secret-registry-init` and `secret-registry-admin` (profile
  `admin`, no network, driven by `scripts/registry.sh` with values on stdin) can write.
- Least privilege: on each request the server resolves the key's `readers` (Compose service names) and compares
  them with the peer IP; anything else gets `ERROR forbidden`. chat-service can never read the root password.
- Consumers: `secret-env [VAR=]KEY ... -- program` (a static binary copied into every image) fetches the keys
  and execs the program with them in its environment; unset/refused/unreachable stops the start with one red
  line naming the key and the fix. Values that change after deploy (LLM, Gemini) are read per call by
  chat-service (#26) and search-service (#25), so a change applies without restart.
- `docker compose up` works with no `.env`; `scripts/setup-env.sh` is removed.

## Rejected
- Keeping `.env` (with or without a generator script): changes need restarts and the file sits in plaintext.
- Redis as the registry: secrets in an unencrypted in-memory store shared with the cache; lost on restart.
- Master key in `.env` or an environment variable: brings `.env` back, which the owner wanted gone.
- HashiCorp Vault / Docker Swarm secrets: a heavy dependency or an orchestrator change for a 7-key stack.
- A MessagePack library in Go: the canonical encoding (sorted keys, smallest headers) is not guaranteed by
  common libraries; ~300 lines of codec are pinned by the shared vectors instead.

## Consequences
- Gain: one command starts the stack; no plaintext secret file; per-service read access; runtime URL changes.
- Lose: the registry must be up before anything starts (it is a dependency of every secret-using service);
  the master key sits on the same host as the data, so encryption protects copies and backups of the data
  volume, not someone with full Docker access to the host. Generated passwords cannot be rotated with `set`
  (MySQL/Redis keep their first value); rotation needs its own procedure.
- Revisit when: the stack runs on more than one host, or secrets need rotation or an audit trail.
