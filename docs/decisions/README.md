# Architecture decisions (ADR)

One file per decision, `NNNN-short-title.md`. An accepted ADR is not edited; a change is a new ADR marked "Supersedes NNNN". Rejected options are recorded so they are not proposed again.

| # | Title | Status |
|---|---|---|
| [0001](0001-original-architecture-retroactive.md) | Original architecture (recorded retroactively) | Superseded in part by 0002–0013 |
| [0002](0002-runtime-servlet-tomcat-java21.md) | Keep Servlet/JSP on Tomcat 9; move to Java 21 | Accepted (2026-12-01) |
| [0003](0003-services-and-repo-layout.md) | Service split and repository layout | Accepted (2026-12-01) |
| [0004](0004-binary-tcp-protocol.md) | Inter-service protocol: framed binary TCP | Accepted (2026-12-01) |
| [0005](0005-llm-access-and-react.md) | LLM access: OpenAI-compatible HTTP, text ReAct, prompts as files | Accepted (2026-12-01) |
| [0006](0006-rag-on-mysql.md) | Hybrid RAG on MySQL with a local bge-m3 service | Accepted (2026-12-01) |
| [0007](0007-chat-service-reads-mysql-readonly.md) | chat-service reads figures directly with a read-only MySQL user | Accepted (owner chose option a, 2026-12-01) |
| [0008](0008-caching.md) | Caching: Redis cache-aside and IndexedDB, both keyed by dataset version | Accepted (approved by owner, 2026-12-01) |
| [0009](0009-data-pipeline-tools.md) | Data pipeline: Python crawler, Flyway container, Python seeder | Accepted (2026-12-01) |
| [0010](0010-frontend.md) | Frontend: JSP shell + vanilla ES modules, WebSocket via JSR-356 | Accepted (2026-12-01) |
| [0011](0011-identity-and-service-trust.md) | One identity source in web; internal services trust web on the private network | Accepted (2026-12-01) |
| [0012](0012-testing-and-ci.md) | Testing strategy and CI | Accepted (2026-12-01) |
| [0013](0013-configuration.md) | Configuration: config.json + .env, fail fast, no defaults in code | Accepted (owner's standing rule) |
| [0014](0014-rejected-spring-boot.md) | Migrate web to Spring Boot | Rejected |
| [0015](0015-rejected-http-between-services.md) | HTTP/JSON (or gRPC) between internal services | Rejected |
| [0016](0016-design-system.md) | Design system: warm editorial theme adapted from the "claude" DESIGN.md analysis | Accepted (2026-12-01) |
| [0017](0017-precomputed-embeddings.md) | Ship precomputed figure embeddings with the dataset | Accepted (2026-12-02) |
| [0018](0018-secret-registry-service.md) | secret-registry-service holds every secret; .env is gone | Accepted (2026-12-02) |
