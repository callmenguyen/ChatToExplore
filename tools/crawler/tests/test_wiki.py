"""Unit tests for HttpWikiClient using recorded JSON fixtures and httpx.MockTransport."""
import json
from pathlib import Path

import httpx
import pytest

from crawler.model import ImageInfo, YearValue
from crawler.wiki import HttpWikiClient, WikiApiError, WikiSettings, _parse_wikidata_year

USER_AGENT = "test-agent/1.0"


def _settings(tmp_path, max_retries: int = 0) -> WikiSettings:
    return WikiSettings(user_agent=USER_AGENT, cache_dir=tmp_path / "cache", min_interval=0.0, timeout=5.0, max_retries=max_retries)

HTTP_FIX = Path(__file__).parent / "fixtures" / "http"


def _load_fixture(name: str) -> dict:
    return json.loads((HTTP_FIX / name).read_text(encoding="utf-8"))


def _make_transport(calls: list[httpx.Request], status: int = 200):
    wiki_data = _load_fixture("wiki_tran_thai_tong.json")
    wd_q4 = _load_fixture("wd_q4.json")
    wd_p19 = _load_fixture("wd_p19_thai_binh.json")
    commons_img = _load_fixture("commons_tran_thai_tong.json")

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request)
        if status != 200:
            return httpx.Response(status, json={"error": "boom"})
        host = request.url.host
        params = dict(request.url.params)
        if host == "vi.wikipedia.org":
            if params.get("titles") == "Trang Không Tồn Tại":
                return httpx.Response(200, json={"query": {"pages": {"-1": {"missing": ""}}}})
            return httpx.Response(200, json=wiki_data)
        if host == "www.wikidata.org":
            if params.get("ids") == "Q4":
                return httpx.Response(200, json=wd_q4)
            if params.get("ids") == "Q36954":
                return httpx.Response(200, json=wd_p19)
            return httpx.Response(200, json={"entities": {params.get("ids", ""): {"missing": ""}}})
        if host == "commons.wikimedia.org":
            return httpx.Response(200, json=commons_img)
        return httpx.Response(404)

    return httpx.MockTransport(handler)


def test_fetch_resolves_redirect_wikidata_and_commons(tmp_path):
    calls: list[httpx.Request] = []
    http_client = httpx.Client(
        transport=_make_transport(calls),
        headers={"User-Agent": USER_AGENT},
    )
    client = HttpWikiClient(_settings(tmp_path), refresh=False, http_client=http_client)
    data = client.fetch("https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_C%E1%BA%A3nh")

    assert data is not None
    assert data.title == "Trần Thái Tông"
    assert data.wikidata_id == "Q4"
    assert data.summary == "Trần Thái Tông (1218 – 1277), tên húy là Trần Cảnh, là vị hoàng đế đầu tiên của nhà Trần."
    assert "## Thân thế" in (data.detail_md or "")
    assert "### Thời thơ ấu" in (data.detail_md or "")
    assert "Xem thêm" not in (data.detail_md or "")
    assert data.birth == YearValue(1218, "exact")
    assert data.death == YearValue(1277, "exact")
    assert data.hometown == "Thái Bình"
    assert data.aliases == ("Trần Cảnh", "Thái Tông")
    assert data.image == ImageInfo(
        url="https://upload.wikimedia.org/wikipedia/commons/a/ab/Tran_Thai_Tong.jpg",
        thumb_url="https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Tran_Thai_Tong.jpg/320px-Tran_Thai_Tong.jpg",
        source_url="https://commons.wikimedia.org/wiki/File:Tran_Thai_Tong.jpg",
        author="Họa sĩ & Khác",
        license="CC BY-SA 4.0",
    )
    assert all(r.headers.get("user-agent") == USER_AGENT for r in calls)
    assert len(calls) == 4

    # Second fetch uses disk cache -> 0 new HTTP requests
    calls.clear()
    data2 = client.fetch("https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_C%E1%BA%A3nh")
    assert data2 == data
    assert calls == []

    # Refresh bypasses cache -> 4 new HTTP requests
    refresh_client = HttpWikiClient(_settings(tmp_path), refresh=True, http_client=http_client)
    refresh_client.fetch("https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_C%E1%BA%A3nh")
    assert len(calls) == 4


def test_missing_page_returns_none(tmp_path):
    calls: list[httpx.Request] = []
    http_client = httpx.Client(transport=_make_transport(calls))
    client = HttpWikiClient(_settings(tmp_path), refresh=False, http_client=http_client)
    assert client.fetch("https://vi.wikipedia.org/wiki/Trang_Kh%C3%B4ng_T%E1%BB%93n_T%E1%BA%A1i") is None


def test_http_error_propagates(tmp_path):
    calls: list[httpx.Request] = []
    http_client = httpx.Client(transport=_make_transport(calls, status=503))
    client = HttpWikiClient(_settings(tmp_path), refresh=False, http_client=http_client)
    with pytest.raises(httpx.HTTPStatusError):
        client.fetch("https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_Th%C3%A1i_T%C3%B4ng")


@pytest.mark.parametrize(
    "time_str, wd_prec, qualifiers, expected",
    [
        ("-0240-00-00T00:00:00Z", 9, {"P1480": [{"datavalue": {"value": {"id": "Q5727902"}}}]}, YearValue(-240, "circa")),
        ("+1401-00-00T00:00:00Z", 7, {}, YearValue(1401, "century")),
        ("+1920-00-00T00:00:00Z", 8, {}, YearValue(1920, "circa")),
        ("+1000-00-00T00:00:00Z", 6, {}, None),
    ],
)
def test_parse_wikidata_year_precisions(time_str, wd_prec, qualifiers, expected):
    claims = {
        "P569": [
            {
                "rank": "normal",
                "mainsnak": {
                    "snaktype": "value",
                    "datavalue": {"type": "time", "value": {"time": time_str, "precision": wd_prec}},
                },
                "qualifiers": qualifiers,
            }
        ]
    }
    assert _parse_wikidata_year(claims, "P569") == expected


PAGE_URL = "https://vi.wikipedia.org/wiki/Tr%E1%BA%A7n_Th%C3%A1i_T%C3%B4ng"


def _scripted(responses: list[httpx.Response], calls: list[httpx.Request]) -> httpx.Client:
    """Serve the given responses in order for vi.wikipedia.org (the page has no wikidata item)."""
    queue = list(responses)

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request)
        return queue.pop(0)

    return httpx.Client(transport=httpx.MockTransport(handler))


NO_ITEM_PAGE = {"query": {"pages": {"1": {"title": "Trần Thái Tông", "extract": "Lead."}}}}


@pytest.fixture
def sleeps(monkeypatch):
    recorded: list[float] = []
    monkeypatch.setattr("crawler.wiki.time.sleep", recorded.append)
    return recorded


def test_429_waits_retry_after_then_succeeds(tmp_path, sleeps):
    calls: list[httpx.Request] = []
    http = _scripted([httpx.Response(429, headers={"Retry-After": "7"}), httpx.Response(200, json=NO_ITEM_PAGE)], calls)
    data = HttpWikiClient(_settings(tmp_path, max_retries=2), refresh=False, http_client=http).fetch(PAGE_URL)
    assert data is not None and data.title == "Trần Thái Tông"
    assert len(calls) == 2 and sleeps == [7.0]


def test_429_gives_up_after_max_retries(tmp_path, sleeps):
    calls: list[httpx.Request] = []
    http = _scripted([httpx.Response(429), httpx.Response(429), httpx.Response(429)], calls)
    with pytest.raises(httpx.HTTPStatusError):
        HttpWikiClient(_settings(tmp_path, max_retries=2), refresh=False, http_client=http).fetch(PAGE_URL)
    assert len(calls) == 3 and len(sleeps) == 2
    assert not (tmp_path / "cache").exists() or not any((tmp_path / "cache").iterdir())


def test_maxlag_api_error_is_retried(tmp_path, sleeps):
    calls: list[httpx.Request] = []
    maxlag = httpx.Response(200, headers={"Retry-After": "5"}, json={"error": {"code": "maxlag", "info": "lagged"}})
    http = _scripted([maxlag, httpx.Response(200, json=NO_ITEM_PAGE)], calls)
    assert HttpWikiClient(_settings(tmp_path, max_retries=1), refresh=False, http_client=http).fetch(PAGE_URL) is not None
    assert sleeps == [5.0]


def test_other_api_error_raises_and_is_not_cached(tmp_path, sleeps):
    calls: list[httpx.Request] = []
    http = _scripted([httpx.Response(200, json={"error": {"code": "internal_api_error", "info": "boom"}})], calls)
    with pytest.raises(WikiApiError, match="internal_api_error"):
        HttpWikiClient(_settings(tmp_path, max_retries=3), refresh=False, http_client=http).fetch(PAGE_URL)
    assert sleeps == []
    assert not (tmp_path / "cache").exists() or not any((tmp_path / "cache").iterdir())
