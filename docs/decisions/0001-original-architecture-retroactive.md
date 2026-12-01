# 0001. Original architecture (recorded retroactively)

- Status: Superseded in part by 0002–0013
- Date: 2026-12-01 · Decision maker: project owner

> Recorded retroactively from the code at commit `bbdfba8`; no ADR existed at the time.

## Context
University final project: a Vietnamese-history timeline where each user added figures through a chatbot.

## Decision (as built)
- Web: Java 11 Servlet/JSP (MVC: controller / BO / DAO / bean / DTO), Tomcat 9 via Cargo, MySQL via
  `DriverManager` (no pool), schema created at runtime from `database.sql`.
- Chat executor: separate Java process, local GGUF model through the `de.kherud:llama` binding, a
  `BlockingQueue` + single worker thread, binary TCP (`DataOutputStream.writeUTF`) on port 8888; the web
  polled for results keyed by `username + message text`.
- Search executor: Python TCP server (port 8887) calling Gemini with Google Search grounding.
- Conversation state kept in DB flags (`figure_flag`, `is_last_user_message`).

## Consequences (observed)
- Kept: Servlet/JSP, the request queue, binary TCP, the Python search service.
- Replaced: local model (→ owner's OpenAI-compatible server), flag state machine (→ ReAct), polling
  (→ WebSocket push), per-user figures (→ curated dataset), hardcoded config and secrets (→ config.json/.env).
