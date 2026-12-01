# Chat agent — Module breakdown

> Status: **Approved 2026-12-01**. Final authority: `docs/RequirementsOutline.md` §3.3.

## 1. Capabilities
- A logged-in user asks questions about Vietnamese historical figures and gets answers in Vietnamese,
  grounded in our dataset when the person is in it.
- When the person is not in our dataset, or the user says our information is wrong, the agent uses
  Google Search and says the answer comes from the web. After a web answer about something our dataset
  lacks, it asks whether the user wants it added; a "yes" gets the fixed refusal (adding is locked).
- When the user asks about a specific person in our dataset, the page scrolls to that card.
- Requests to add, edit or delete figures are refused with a fixed message.
- The user sees progress (thinking / searching) and gets a clear error instead of a fake answer when
  something fails.
- The user's chat history is kept across visits.

## 2. Screens
- Floating chat button → chat panel (message list, input, send button).
- Visitor: panel shows "Đăng nhập để trò chuyện" with login/register links; no input.
- Message bubbles: user (plain text, escaped), assistant (Markdown, sanitized), status line
  ("Đang tìm trong dữ liệu…", "Đang tìm trên Google…"), error bubble.
- While a request is in flight the input is disabled.

## 3. Flows
### 3.1. Ask
1. Browser sends `{type:"ask", text}` over the WebSocket `/ws/chat` (session-authenticated).
2. `web` forwards a `SUBMIT` frame (request id, username, text, recent history) to `chat-service`.
3. `chat-service` enqueues the request; full queue → immediate `busy` result.
4. The worker runs the ReAct loop; each tool call is pushed back as a `status` event; `scroll_to` is
   pushed as an `action` event.
5. Final answer pushed as `answer`; `web` saves the user message and the answer to history and relays
   events to the browser.
### 3.2. ReAct loop (chat-service)
- The LLM receives the system prompt (from a prompt file), tool descriptions, history and the question,
  and must reply in the format `Thought: … / Action: <tool> / Action Input: <json>` or
  `Thought: … / Final Answer: …`.
- Each action is executed and its result appended as `Observation: …`; loop until `Final Answer` or the
  step limit.
### 3.3. Tools
| Tool | Input | Does |
|---|---|---|
| `search_figures` | `{query}` | Hybrid search (keyword + semantic, merged by RRF) over our figures; returns top-k with id, name, years, short info, score |
| `get_figure` | `{id}` | Full record of one figure |
| `web_search` | `{query}` | Calls `search-service` (Gemini + Google Search); returns text + source URLs |
| `scroll_to` | `{id}` | Emits the frontend action; returns "ok" |

There is **no** tool that writes data.

## 4. Fixed business rules
- Only logged-in users; the WebSocket handshake without a valid session is closed with code 4401.
- One in-flight request per user; a second `ask` while pending gets `{type:"error", code:"in_flight"}`.
- System prompts, tool descriptions and few-shot examples live in files under
  `services/chat-service/prompts/`; none are inlined in code.
- Limits from `config.json`: `chat.maxSteps`, `chat.historyTurns`, `chat.queueCapacity`,
  `chat.searchTopK`, `chat.ragMinScore`, LLM timeouts. No defaults in code.
- `web_search` is allowed only when the best `search_figures` score is below `chat.ragMinScore`, or the
  user's message disputes our data; answers using it must cite the web sources.
- `scroll_to` is called only for ids returned by `search_figures`/`get_figure` in the same request.
- If the model gives its final answer without calling `scroll_to`, the agent scrolls itself to the figure the
  answer names: among ids from `search_figures` with score ≥ `chat.ragMinScore` or read with `get_figure`, the
  highest-scoring one whose name appears in the answer (case-insensitive). No name in the answer → no scroll.
- After a successful `web_search`, unless the message disputes our data, the agent appends the offer in
  `prompts/add-offer.txt` to the answer. When the previous assistant turn ends with that offer and the reply
  matches `prompts/affirm.txt` ("có", "ok", "đồng ý", …), the reply gets the fixed refusal without an LLM call.
- `web_search` failure: the observation tells the model to say the web could not be searched and not to
  answer from its own memory.
- Add/edit/delete intent → final answer exactly: "Hiện tại bạn chưa có quyền thêm hoặc sửa thông tin
  danh nhân." (text kept in a prompt file).
- Unparseable LLM output: one corrective retry per step; still unparseable → `error` event.
- Step limit reached → `error` event "Không thể hoàn tất câu trả lời". No partial answer is saved.
- LLM unreachable / timeout → `error` event "Chatbot tạm thời không khả dụng"; nothing saved.
- Only successful turns are saved to history. History sent to the LLM = last `chat.historyTurns` turns.

## 5. Data contract
- `chat_messages(id, username → users.username, role ENUM('user','assistant'), content, created_at)`;
  the `is_last_user_message` column is removed.
- WebSocket events (server → browser): `status{text}`, `action{type:"scroll_to", figureId, anchorYear}`,
  `answer{markdown, sources[]}`, `error{code, message}`, `busy{}`.
- TCP frames between `web`, `chat-service`, `search-service`, `embedding-service`: `docs/protocol.md`.

## 6. Upgrades and limits
- One worker thread → one LLM call at a time (request queue design kept on purpose).
- Old `chat_messages` rows are not migrated (fresh database).

## 7. Acceptance criteria
| Code | Scenario | Expected |
|---|---|---|
| CH-01 | Visitor opens chat | Login prompt, no input; WebSocket not opened |
| CH-02 | WebSocket handshake without session | Closed with 4401 |
| CH-03 | "Trần Hưng Đạo là ai?" (in dataset) | Answer built from our record; `scroll_to` for that card; page scrolls |
| CH-04 | "tran hung dao" (no diacritics) | `search_figures` still finds him (keyword match is accent-insensitive) |
| CH-05 | "Vị tướng ba lần đánh thắng quân Nguyên" (no name) | Semantic search finds Trần Hưng Đạo in top-k |
| CH-06 | Person not in dataset | `web_search` used; answer cites web sources; no `scroll_to` |
| CH-07 | "Thông tin về X bị sai" | `web_search` used for X; answer contrasts web info with ours; dataset unchanged |
| CH-08 | "Thêm Nguyễn Văn A vào timeline" / "Sửa năm sinh của X" | Fixed refusal text; no data change |
| CH-09 | Second `ask` while one is pending | `in_flight` error; first request unaffected |
| CH-10 | Queue full | `busy` event shown as "Hệ thống đang bận, vui lòng thử lại" |
| CH-11 | LLM server down | Error "Chatbot tạm thời không khả dụng"; nothing saved to history |
| CH-12 | LLM returns malformed text twice in a step | `error` event; nothing saved |
| CH-13 | Model loops past `chat.maxSteps` | `error` event; nothing saved |
| CH-14 | Reload after a successful turn | History shows the turn |
| CH-15 | User B requests history | Only B's messages; never A's |
| CH-16 | Answer Markdown contains `<img onerror=…>` | Rendered inert |
| CH-17 | Prompt files changed, service restarted | New prompt used without code change |
| CH-18 | In-dataset person, model forgets `scroll_to` | The agent scrolls to the card the answer names |
| CH-19 | Person not in dataset, web search succeeds | Answer from the web ends with "Thông tin này chưa có trong dữ liệu của ChatToExplore. Bạn có muốn bổ sung vào dòng thời gian không?"; reply "Có" → fixed refusal; reply "Không" → normal answer |
| CH-20 | Web search fails (quota, retired model) | Answer says the web could not be searched; no answer from the model's memory; search-service log carries Google's error text |

## 8. Handover
- Unit tests: ReAct parser (valid, malformed, final answer), tool dispatcher, refusal routing, step limit,
  RRF merge; fake LLM server in tests (test double, not used at runtime).
- Integration: chat-service ↔ search/embedding over TCP with test servers; WebSocket auth test.
- Manual run against the owner's real LLM endpoint for CH-03, CH-05, CH-06, CH-08; report results.
