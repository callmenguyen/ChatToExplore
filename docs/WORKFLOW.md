# Workflow — ChatToExplore

## Branches and commits
- Default branch `main` (not protected by owner choice; still: every change via PR with green CI, no force-push).
- Issue branches: `feat/<N>-slug`, `fix/<N>-slug`; others: `docs/…`, `ci/…`, `chore/…`.
- Conventional commits: `feat(scope): …`, `fix(scope): …`, `docs: …`, `ci: …`, `chore(deps): …`, `test: …`.

## Issue → PR
1. Every piece of work has an issue (Bug/Feature form), small enough for one PR.
2. Branch, implement, run checks locally, add user-visible changes to CHANGELOG `[Unreleased]`, add a `prompts/LOG.md` entry.
3. PR per template. `Closes #N` only when verified; if something needs the real environment → `Refs #N`.
4. Green CI → merge (merge commit) → branch deleted automatically.

## CI
- Workflow `CI`: on push to `main`, PRs, manual runs, and `workflow_call`.
- Runs: Maven `verify` (build + unit/integration tests, Testcontainers) for every Java module; `uv run pytest`
  per Python package; `node --test` for JS modules; Docker image builds. Steps are added as services land.
- No secrets in CI; config uses dummy values. Dependency audit is advisory.
- Browser end-to-end tests are **not** in CI unless the owner approves (GitHub Actions minutes).
- Job names (the status-check contexts to require if `main` is ever protected): `Java build and tests`,
  `Python workspace`, `Go modules (unit tests only)`, `JS unit tests`, `Docker image builds (no push)`.
- The Docker job only builds images (`docker compose build`); nothing is started or pushed.

## Release
1. Version PR: bump the version in the root `pom.xml`, rename `[Unreleased]` → `[X.Y.Z] - YYYY-MM-DD`, update compare links.
2. After merge: `git tag -a vX.Y.Z -m "…" && git push origin vX.Y.Z` on `main`.
3. `gh release create vX.Y.Z --verify-tag --notes-file notes.md` (notes from CHANGELOG).
4. Artifacts: Docker images built in CI (publishing to GHCR is a later decision).
- Never move or reuse a tag. A bad release → a new patch release.
