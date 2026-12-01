"""HTTP client for Vietnamese Wikipedia, Wikidata, and Wikimedia Commons."""
from __future__ import annotations

import hashlib
import html
import json
import re
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any
from urllib.parse import unquote, urlencode, urlparse

import httpx

from crawler.model import ImageInfo, WikiData, YearValue

_VI_WIKI_API = "https://vi.wikipedia.org/w/api.php"
_WIKIDATA_API = "https://www.wikidata.org/w/api.php"
_COMMONS_API = "https://commons.wikimedia.org/w/api.php"
_RETRY_STATUSES = frozenset({429, 500, 502, 503, 504})
_RETRY_API_ERRORS = frozenset({"maxlag", "ratelimited"})


class WikiApiError(RuntimeError):
    """The MediaWiki/Wikibase API answered with an error object (never treated as "page not found")."""


@dataclass(frozen=True)
class WikiSettings:
    """HTTP behaviour of the crawler, read from config.json section `crawler` (no defaults in code)."""

    user_agent: str
    cache_dir: Path
    min_interval: float
    timeout: float
    max_retries: int

_HEADING_RE = re.compile(r"^(={2,6})\s*(.+?)\s*\1\s*$", re.MULTILINE)
_HTML_TAG_RE = re.compile(r"<[^>]+>")
_SKIP_SECTIONS = frozenset(
    {"xem thêm", "tham khảo", "chú thích", "liên kết ngoài", "nguồn tham khảo"}
)


def _strip_html(text: str | None) -> str | None:
    if not text:
        return None
    cleaned = _HTML_TAG_RE.sub("", text)
    cleaned = html.unescape(cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return cleaned or None


def _title_from_url(wiki_url: str) -> str | None:
    parsed = urlparse(wiki_url)
    path = parsed.path
    if "/wiki/" not in path:
        return None
    raw_title = path.split("/wiki/", 1)[1]
    if not raw_title:
        return None
    return unquote(raw_title).replace("_", " ")


def _extract_to_markdown(extract: str | None) -> tuple[str | None, str | None]:
    """Split MediaWiki plain-text extract into (summary, detail_md)."""
    if not extract:
        return None, None
    text = extract.strip()
    if not text:
        return None, None

    matches = list(_HEADING_RE.finditer(text))
    lead = text[: matches[0].start()].strip() if matches else text
    summary = re.sub(r"\s+", " ", lead).strip() or None

    parts: list[str] = []
    if lead:
        parts.append(lead)

    for idx, m in enumerate(matches):
        level = len(m.group(1))
        heading = m.group(2).strip()
        start = m.end()
        end = matches[idx + 1].start() if idx + 1 < len(matches) else len(text)
        body = text[start:end].strip()
        if not body or heading.lower() in _SKIP_SECTIONS:
            continue
        parts.append(f"{'#' * level} {heading}\n\n{body}")

    detail_md = "\n\n".join(parts).strip() or None
    return summary, detail_md


def _pick_claim(claims: dict[str, Any], prop: str) -> dict[str, Any] | None:
    prop_claims = claims.get(prop)
    if not prop_claims:
        return None
    preferred = [c for c in prop_claims if c.get("rank") == "preferred"]
    if preferred:
        return preferred[0]
    normal = [c for c in prop_claims if c.get("rank", "normal") == "normal"]
    return normal[0] if normal else None


def _parse_wikidata_year(claims: dict[str, Any], prop: str) -> YearValue | None:
    claim = _pick_claim(claims, prop)
    if not claim:
        return None
    mainsnak = claim.get("mainsnak", {})
    if mainsnak.get("snaktype") != "value":
        return None
    val = mainsnak.get("datavalue", {}).get("value", {})
    time_str = val.get("time")
    wd_prec = val.get("precision")
    if not isinstance(time_str, str) or not isinstance(wd_prec, int):
        return None

    m = re.match(r"^([+-])(\d+)-", time_str)
    if not m:
        return None
    year = int(m.group(2))
    if m.group(1) == "-":
        year = -year

    # Check P1480 (sourcing circumstances) = Q5727902 (circa)
    circa_qual = claim.get("qualifiers", {}).get("P1480", [])
    is_circa = any(
        q.get("datavalue", {}).get("value", {}).get("id") == "Q5727902"
        for q in circa_qual
    )

    if wd_prec >= 9:
        precision = "circa" if is_circa else "exact"
    elif wd_prec == 8:
        precision = "circa"
    elif wd_prec == 7:
        precision = "century"
    else:
        return None

    return YearValue(year=year, precision=precision)  # type: ignore[arg-type]


class HttpWikiClient:
    """WikiClient implementation using httpx with rate limiting and on-disk caching."""

    def __init__(
        self,
        settings: WikiSettings,
        *,
        refresh: bool,
        http_client: httpx.Client | None = None,
    ) -> None:
        self.settings = settings
        self.cache_dir = settings.cache_dir
        self.refresh = refresh
        self.min_interval = settings.min_interval
        self._last_request_at = 0.0
        self._owns_client = http_client is None
        self._client = http_client or httpx.Client(
            headers={"User-Agent": settings.user_agent},
            timeout=settings.timeout,
            follow_redirects=True,
        )

    def close(self) -> None:
        if self._owns_client:
            self._client.close()

    def __enter__(self) -> HttpWikiClient:
        return self

    def __exit__(self, *_: object) -> None:
        self.close()

    def _get_json(self, url: str, params: dict[str, str]) -> dict[str, Any]:
        key_src = f"{url}?{urlencode(sorted(params.items()))}".encode("utf-8")
        cache_file = self.cache_dir / f"{hashlib.sha256(key_src).hexdigest()}.json"

        if not self.refresh and cache_file.exists():
            return json.loads(cache_file.read_text(encoding="utf-8"))

        data = self._request_with_retries(url, params)

        self.cache_dir.mkdir(parents=True, exist_ok=True)
        cache_file.write_text(
            json.dumps(data, ensure_ascii=False),
            encoding="utf-8",
        )
        return data

    def _throttle(self) -> None:
        elapsed = time.monotonic() - self._last_request_at
        if self._last_request_at > 0 and elapsed < self.min_interval:
            time.sleep(self.min_interval - elapsed)

    def _backoff_seconds(self, attempt: int, retry_after: str | None) -> float:
        if retry_after is not None and retry_after.strip().isdigit():
            return float(retry_after.strip())
        return max(1.0, self.min_interval) * (2**attempt)

    def _request_with_retries(self, url: str, params: dict[str, str]) -> dict[str, Any]:
        """GET with throttling; retries 429/5xx and maxlag/ratelimited API errors, then raises."""
        attempt = 0
        while True:
            self._throttle()
            resp = self._client.get(url, params=params)
            self._last_request_at = time.monotonic()
            retryable = resp.status_code in _RETRY_STATUSES
            data: Any = None
            if not retryable:
                resp.raise_for_status()
                data = resp.json()
                error = data.get("error") if isinstance(data, dict) else None
                if isinstance(error, dict):
                    if error.get("code") not in _RETRY_API_ERRORS:
                        raise WikiApiError(f"{url}: {error.get('code')}: {error.get('info')}")
                    retryable = True
            if not retryable:
                return data
            if attempt >= self.settings.max_retries:
                if resp.status_code in _RETRY_STATUSES:
                    resp.raise_for_status()
                raise WikiApiError(f"{url}: still rate-limited after {attempt} retries")
            time.sleep(self._backoff_seconds(attempt, resp.headers.get("Retry-After")))
            attempt += 1

    def _fetch_entity(self, qid: str, props: str) -> dict[str, Any] | None:
        data = self._get_json(
            _WIKIDATA_API,
            {
                "action": "wbgetentities",
                "ids": qid,
                "props": props,
                "languages": "vi",
                "format": "json",
            },
        )
        entity = data.get("entities", {}).get(qid)
        if not entity or "missing" in entity:
            return None
        return entity

    def _fetch_commons_image(self, filename: str) -> ImageInfo | None:
        data = self._get_json(
            _COMMONS_API,
            {
                "action": "query",
                "titles": f"File:{filename}",
                "prop": "imageinfo",
                "iiprop": "url|extmetadata",
                "iiurlwidth": "320",
                "format": "json",
            },
        )
        pages = data.get("query", {}).get("pages", {})
        for page in pages.values():
            if "missing" in page:
                return None
            ii_list = page.get("imageinfo")
            if not ii_list:
                return None
            info = ii_list[0]
            url = info.get("url")
            if not url:
                return None
            thumb_url = info.get("thumburl") or url
            source_url = info.get("descriptionurl") or f"https://commons.wikimedia.org/wiki/File:{filename}"
            ext = info.get("extmetadata", {})
            author = _strip_html(ext.get("Artist", {}).get("value"))
            license_name = _strip_html(ext.get("LicenseShortName", {}).get("value"))
            return ImageInfo(
                url=url,
                thumb_url=thumb_url,
                source_url=source_url,
                author=author,
                license=license_name,
            )
        return None

    def fetch(self, wiki_url: str) -> WikiData | None:
        title = _title_from_url(wiki_url)
        if not title:
            return None

        wiki_resp = self._get_json(
            _VI_WIKI_API,
            {
                "action": "query",
                "titles": title,
                "redirects": "1",
                "prop": "extracts|pageprops",
                "ppprop": "wikibase_item",
                "explaintext": "1",
                "exsectionformat": "wiki",
                "format": "json",
            },
        )
        pages = wiki_resp.get("query", {}).get("pages", {})
        page = next(iter(pages.values()), None)
        if not page or "missing" in page:
            return None

        resolved_title = page.get("title") or title
        summary, detail_md = _extract_to_markdown(page.get("extract"))
        qid = page.get("pageprops", {}).get("wikibase_item")

        birth: YearValue | None = None
        death: YearValue | None = None
        hometown: str | None = None
        aliases: tuple[str, ...] = ()
        image: ImageInfo | None = None

        if qid:
            entity = self._fetch_entity(qid, "claims|aliases|labels")
            if entity is None:
                qid = None
            else:
                claims = entity.get("claims", {})
                birth = _parse_wikidata_year(claims, "P569")
                death = _parse_wikidata_year(claims, "P570")

                raw_aliases = [
                    a["value"].strip()
                    for a in entity.get("aliases", {}).get("vi", [])
                    if isinstance(a.get("value"), str) and a["value"].strip()
                ]
                aliases = tuple(dict.fromkeys(raw_aliases))

                p19_claim = _pick_claim(claims, "P19")
                if p19_claim:
                    p19_qid = (
                        p19_claim.get("mainsnak", {})
                        .get("datavalue", {})
                        .get("value", {})
                        .get("id")
                    )
                    if isinstance(p19_qid, str):
                        p19_ent = self._fetch_entity(p19_qid, "labels")
                        if p19_ent:
                            hometown = (
                                p19_ent.get("labels", {})
                                .get("vi", {})
                                .get("value")
                            )

                p18_claim = _pick_claim(claims, "P18")
                if p18_claim:
                    filename = (
                        p18_claim.get("mainsnak", {})
                        .get("datavalue", {})
                        .get("value")
                    )
                    if isinstance(filename, str) and filename.strip():
                        image = self._fetch_commons_image(filename.strip())

        return WikiData(
            title=resolved_title,
            wikidata_id=qid,
            summary=summary,
            detail_md=detail_md,
            birth=birth,
            death=death,
            hometown=hometown,
            aliases=aliases,
            image=image,
        )
