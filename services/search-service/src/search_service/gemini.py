"""Gemini with Google Search grounding: one query → answer text + web sources."""

from __future__ import annotations

from collections.abc import Callable
from typing import Any

SYSTEM_INSTRUCTION = (
    "Bạn là trợ lý tra cứu lịch sử Việt Nam. Trả lời bằng tiếng Việt, ngắn gọn và chỉ dựa trên kết quả "
    "Google Search. Nêu năm sinh, năm mất, quê quán và sự kiện chính khi có. Nếu không tìm thấy thông tin "
    "đáng tin cậy, nói rõ là không tìm thấy; không bịa thông tin."
)


class SearchFailed(Exception):
    """Gemini could not answer; the message never contains the API key."""


def extract(response: Any) -> tuple[str, list[dict[str, str]]]:
    """Answer text and unique http(s) grounding sources [{title, url}] from a GenerateContentResponse."""
    text = (getattr(response, "text", None) or "").strip()
    if not text:
        raise SearchFailed("web search returned no text")
    sources: list[dict[str, str]] = []
    seen: set[str] = set()
    for cand in getattr(response, "candidates", None) or []:
        meta = getattr(cand, "grounding_metadata", None)
        for chunk in getattr(meta, "grounding_chunks", None) or []:
            web = getattr(chunk, "web", None)
            url = getattr(web, "uri", None)
            if not isinstance(url, str) or not url.startswith(("https://", "http://")) or url in seen:
                continue
            seen.add(url)
            sources.append({"title": getattr(web, "title", None) or url, "url": url})
    return text, sources


def _default_client(api_key: str, timeout_ms: int) -> Any:
    from google import genai
    from google.genai import types

    return genai.Client(api_key=api_key, http_options=types.HttpOptions(timeout=timeout_ms))


MAX_ERROR_CHARS = 200


class GeminiSearcher:
    """A new client per call, so a key changed in the registry is used on the next request."""

    def __init__(self, *, model: str, timeout_seconds: float,
                 client_factory: Callable[[str, int], Any] = _default_client) -> None:
        self._model = model
        self._timeout_ms = int(timeout_seconds * 1000)
        self._client_factory = client_factory

    def search(self, api_key: str, query: str) -> tuple[str, list[dict[str, str]]]:
        try:
            from google.genai import types

            config = types.GenerateContentConfig(
                tools=[types.Tool(google_search=types.GoogleSearch())],
                system_instruction=SYSTEM_INSTRUCTION,
            )
            client = self._client_factory(api_key, self._timeout_ms)
            response = client.models.generate_content(model=self._model, contents=[query], config=config)
        except Exception as exc:  # str(exc) may echo request details; report the type, status and Google's own message
            status = getattr(exc, "code", None)
            detail = f"{type(exc).__name__} {status}" if isinstance(status, int) else type(exc).__name__
            message = getattr(exc, "message", None)  # APIError: the error text from the response body (e.g. model retired)
            if isinstance(message, str) and message.strip():
                detail += ": " + message.strip()[:MAX_ERROR_CHARS]
            raise SearchFailed(f"web search failed: {detail}") from exc
        return extract(response)
