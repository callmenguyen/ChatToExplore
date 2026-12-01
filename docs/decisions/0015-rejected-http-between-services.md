# 0015. HTTP/JSON (or gRPC) between internal services

- Status: Rejected
- Date: 2026-12-01 · Decision maker: project owner

Rejected: the owner keeps binary TCP between services (ADR 0004). HTTP is used only at the edge (browser ↔
`web`) and for outbound calls to the LLM server and Google APIs.
