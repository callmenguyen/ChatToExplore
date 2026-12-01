# 0005. LLM access: OpenAI-compatible HTTP, text ReAct, prompts as files

- Status: Accepted (2026-12-01)
- Date: 2026-12-01 · Decision maker: project owner

## Context
The owner runs an OpenAI-compatible server (Ollama behind an auth proxy and a temporary Cloudflare URL).
It has no native tool calling and no embeddings endpoint. The URL changes every run.

## Decision
- `chat-service` calls `POST {LLM_BASE_URL}/chat/completions` with `java.net.http.HttpClient` and Jackson;
  no vendor SDK. Model name in `config.json` (`llm.model`); base URL and key in `.env`.
- Agent = text ReAct (`Thought / Action / Action Input / Observation / Final Answer`) with a strict parser
  and one corrective retry per step (ChatAgent §4).
- All prompts (system, tool descriptions, few-shot examples, refusal text) are files in
  `services/chat-service/prompts/`, loaded at startup; changing them needs no code change.
- Timeouts and step limits from config; failure → error event, never a made-up answer.

## Rejected
- Native tool calling: unsupported by the server.
- Local model inside chat-service (old `de.kherud:llama` binding): the owner hosts the LLM separately.

## Consequences
- Gain: works with any OpenAI-compatible endpoint; prompts reviewable in PRs.
- Lose: text parsing is less robust than native tool calls (mitigated by parser tests and retry).
- Revisit when: the server supports native tool calling.
