# 0010. Frontend: JSP shell + vanilla ES modules, WebSocket via JSR-356

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
UI is one page (timeline, sidebar, detail pane, chat). The owner keeps JSP. Time is tight.

## Decision
- `index.jsp` renders the shell; behavior in vanilla ES modules (no bundler, no framework).
- `marked` + `DOMPurify` vendored as static files; every Markdown render goes through DOMPurify.
- WebSocket endpoint `@ServerEndpoint("/ws/chat")` (Tomcat JSR-356) with the HTTP session passed via a
  `ServerEndpointConfig.Configurator`.
- Pure functions (year formatting, cursor/cache logic) tested with `node --test`.
- jQuery is not used in new code; old files are removed as their features are rewritten.

## Rejected
- React/Vue SPA: a build pipeline and framework the owner did not ask for; JSP is part of the chosen stack.

## Consequences
- Revisit when: the UI grows beyond one page.
