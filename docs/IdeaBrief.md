# Idea brief — ChatToExplore (takeover & re-scope)

**Date:** 2026-12-01 · **Decision maker:** project owner · **Status:** approved 2026-12-01

## Project type

- **B. Multi-user web app** (reduced): public read-only timeline, login only for chat. Roles: `user` now; an `editor`/`admin` role is reserved for the future moderated-editing feature.
- **C. Internal services**: web, chat-service, search-service, embedding-service talk over a documented binary TCP protocol.
- **G. Data pipeline**: a crawler builds the figure dataset from two source CSVs; a seeder loads it at deploy.

## Problem

Learning Vietnamese history usually means scattered Wikipedia pages and lists of names with no sense of
*when* people lived relative to each other or who ruled at the time. The current app makes each user add
figures one by one through a chatbot, so the timeline starts almost empty and the data quality depends
on the LLM.

## Target users

1. **Visitor** (no account): browses the full timeline to see who lived when, under which ruler, and
   reads a figure's details.
2. **Logged-in learner**: asks the chatbot questions; the bot answers from our curated dataset, falls
   back to Google Search, and scrolls the timeline to the figure being discussed.

Also served: an **interviewer/reviewer** who clones the repo and runs it locally.

## Scope v1

1. **Anyone can browse a complete timeline** of historical figures, preloaded at deploy, including
   **every king and lord ("nguyên thủ") regardless of their historical merit**. Ruler cards have a distinct
   color and sit at their reign start; other figures sit at their (estimated) birth year; figures with no
   usable date go to a separate list on the left. The list loads by infinite scroll (no pagination UI)
   with a client cache.
2. **Anyone can open a figure's detail pane** (large right-side pane) from a compact card
   (image, name, years, short info; rulers also show reign years).
3. **A logged-in user can chat with a ReAct agent** that retrieves from our database (keyword + semantic
   hybrid search), uses Google Search when the figure is missing or the user says our data is wrong,
   scrolls the timeline to a figure over WebSocket, and refuses add/edit requests.
4. **An operator can run the whole stack with one `docker compose up`**, the dataset seeded
   automatically, configured only through `config.json` and `.env`.
5. **A maintainer can rebuild the dataset reproducibly** by running the crawler on the two source CSVs.

## Out of scope v1

- Users adding or editing figures. The UI and endpoints stay in the code but are **locked**; a moderated
  contribution workflow is a future feature.
- Coloring timeline regions by ruler; branching the timeline for parallel regimes (Nam–Bắc triều,
  Trịnh–Nguyễn).
- Deploying the LLM server (owner-managed, OpenAI-compatible endpoint), Kubernetes, cloud deploy.
- Native LLM tool calling (the server does not support it; the agent uses text ReAct).
- User image upload (locked together with editing).
- Multi-language UI.

## Constraints

- **Stack kept on purpose ("nostalgic"):** Java Servlet/JSP on Tomcat 9; binary TCP between services;
  BlockingQueue request queue in chat-service. MySQL stays the database. Python services use `uv`.
- **New pieces:** Redis cache, WebSocket, local `BAAI/bge-m3` embedding service, Docker Compose.
- **Sensitive data:** user passwords (must be hashed), LLM/Gemini API keys (only in `.env`).
- **Realtime:** chat answers and frontend actions pushed over WebSocket (replaces polling).
- **Language:** UI in Vietnamese; code, docs, README in English, plus `README.vi.md`.
- **Budget:** free tiers only (Gemini free tier, owner's LLM server). **Time:** tight.
- **Data licensing:** Wikipedia/Wikidata text and Wikimedia images require attribution (CC BY-SA).

## Success measures

- On a clean machine, `docker compose up` brings the app up and the timeline shows **all 147 rulers**
  from the rulers CSV plus the figures from the figures CSV (minus any listed as unresolved in a crawl
  report), with no manual DB step.
- Asking the chatbot about a figure in the dataset returns an answer grounded in our data and scrolls
  the page to that card; asking to add/edit returns a refusal.
- CI is green on every PR (build + unit tests for all services).
- The README explains the architecture, the TCP protocol, and the trade-offs well enough to defend in
  an interview.

## Resolved questions (2026-12-01)

1. **Images:** hotlink Wikimedia thumbnails, with attribution in the detail pane.
2. **Chat history:** kept per user; only the last N turns are sent to the LLM.
3. **Dataset review:** sub-agents propose fixes for rows the crawler could not resolve into a review
   file; the owner spot-checks before the dataset is committed.
4. **Registration:** open to anyone.
