# Changelog

All notable changes to ChatToExplore are documented here. Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versioning: [Semantic Versioning](https://semver.org/).

<!-- Groups per version: ### Added · ### Changed · ### Fixed · ### Removed · ### Security · ### Maintenance · ### Upgrade notes -->

## [Unreleased]

### Added
- Project documentation: idea brief, requirements outline, module specs with acceptance criteria, ADRs 0001–0016, `DESIGN.md`.
- Source lists of rulers and historical figures (`data/sources/`).
- CI workflow, issue/PR templates, Dependabot.
- Inter-service protocol CTE1 (`docs/protocol.md`): framed binary TCP + MessagePack, with Java (`libs/protocol-java`) and Python (`libs/protocol-py`) codecs, servers and clients that produce byte-identical frames (shared test vectors), and a `cte-dump` debugging tool ([#12](https://github.com/callmenguyen/ChatToExplore/issues/12)).

### Changed
- Repository layout: `services/web` (Maven module under a root aggregator, Java 21), `services/search-service` (uv workspace member), `legacy/chat_executor` (outside the build). Run commands updated in README ([#10](https://github.com/callmenguyen/ChatToExplore/issues/10)).

[Unreleased]: https://github.com/callmenguyen/ChatToExplore/commits/main
