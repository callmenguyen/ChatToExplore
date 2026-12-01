# Changelog

All notable changes to ChatToExplore are documented here. Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versioning: [Semantic Versioning](https://semver.org/).

<!-- Groups per version: ### Added · ### Changed · ### Fixed · ### Removed · ### Security · ### Maintenance · ### Upgrade notes -->

## [Unreleased]

### Added
- Project documentation: idea brief, requirements outline, module specs with acceptance criteria, ADRs 0001–0016, `DESIGN.md`.
- Source lists of rulers and historical figures (`data/sources/`).
- CI workflow, issue/PR templates, Dependabot.
- Inter-service protocol CTE1 (`docs/protocol.md`): framed binary TCP + MessagePack, with Java (`libs/protocol-java`) and Python (`libs/protocol-py`) codecs, servers and clients that produce byte-identical frames (shared test vectors), and a `cte-dump` debugging tool ([#12](https://github.com/callmenguyen/ChatToExplore/issues/12)).

- Configuration loader for Java (`libs/config-java`) and Python (`libs/config-py`): `config.json` + environment overrides, no defaults in code, a missing key stops the service with one red line naming the key and the file; `docs/configuration.md` lists every key ([#11](https://github.com/callmenguyen/ChatToExplore/issues/11)).

### Changed
- `web` reads its database and chat-backend settings from `config.json` + `.env` (connects as `app_rw` through a HikariCP pool) and no longer creates the schema at startup ([#11](https://github.com/callmenguyen/ChatToExplore/issues/11)).
- Repository layout: `services/web` (Maven module under a root aggregator, Java 21), `services/search-service` (uv workspace member), `legacy/chat_executor` (outside the build). Run commands updated in README ([#10](https://github.com/callmenguyen/ChatToExplore/issues/10)).

### Security
- The database password hardcoded in `DatabaseManager.java` is removed from the code; it remains in git history and must be treated as leaked (rotate it) ([#11](https://github.com/callmenguyen/ChatToExplore/issues/11)).

[Unreleased]: https://github.com/callmenguyen/ChatToExplore/commits/main
