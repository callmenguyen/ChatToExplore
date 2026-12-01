"""search-service: SEARCH_REQ → SEARCH_RES over CTE1, Gemini key read from secret-registry-service per call."""
import uuid
from types import SimpleNamespace

import pytest
from cte_config import Config, ConfigError
from cte_protocol import Frame, MessageType, ProtocolError, request, serve

from search_service.gemini import GeminiSearcher, SearchFailed, extract
from search_service.registry import RegistryClient, SecretUnavailable
from search_service.service import SearchHandler, load_settings

MAX = 1 << 16


# ---- a fake secret-registry-service -------------------------------------------------------------

def fake_registry(values):
    """values: key → str | None, or an exception code string prefixed with '!' (e.g. '!forbidden')."""
    calls = []

    def handler(frame, send):
        key = frame.payload["key"]
        calls.append(key)
        v = values.get(key)
        if isinstance(v, str) and v.startswith("!"):
            send(Frame(MessageType.ERROR, frame.request_id, {"code": v[1:], "message": f"{v[1:]} for {key}"}))
        else:
            send(Frame(MessageType.REGISTRY_VALUE, frame.request_id, {"key": key, "value": v, "updatedAt": "t" if v else None}))

    srv = serve("127.0.0.1", 0, MAX, handler)
    return srv, calls


@pytest.fixture
def registry():
    servers = []

    def make(values):
        srv, calls = fake_registry(values)
        servers.append(srv)
        return RegistryClient("127.0.0.1", srv.port, timeout=2, max_payload=MAX), calls

    yield make
    for s in servers:
        s.close()


def test_registry_client_returns_value_or_none(registry):
    client, calls = registry({"GEMINI_API_KEY": "AIza-test", "OTHER": None})
    assert client.get("GEMINI_API_KEY") == "AIza-test"
    assert client.get("OTHER") is None
    assert calls == ["GEMINI_API_KEY", "OTHER"]


def test_registry_client_reports_refusal_and_unreachable(registry):
    client, _ = registry({"GEMINI_API_KEY": "!forbidden"})
    with pytest.raises(SecretUnavailable, match="refused GEMINI_API_KEY"):
        client.get("GEMINI_API_KEY")
    import socket
    s = socket.socket(); s.bind(("127.0.0.1", 0)); port = s.getsockname()[1]; s.close()
    with pytest.raises(SecretUnavailable, match=f"unreachable at 127.0.0.1:{port}"):
        RegistryClient("127.0.0.1", port, timeout=1, max_payload=MAX).get("GEMINI_API_KEY")


# ---- grounding extraction ----------------------------------------------------------------------

def response(text, chunks):
    web = [SimpleNamespace(web=SimpleNamespace(title=t, uri=u)) for t, u in chunks]
    cand = SimpleNamespace(grounding_metadata=SimpleNamespace(grounding_chunks=web))
    return SimpleNamespace(text=text, candidates=[cand])


def test_extract_returns_text_and_unique_http_sources():
    text, sources = extract(response("  Trần Hưng Đạo (1228–1300) ...  ", [
        ("vi.wikipedia.org", "https://vertexaisearch.cloud.google.com/a"),
        ("vi.wikipedia.org", "https://vertexaisearch.cloud.google.com/a"),
        ("bad", "javascript:alert(1)"),
        (None, "https://example.org/b"),
    ]))
    assert text == "Trần Hưng Đạo (1228–1300) ..."
    assert sources == [{"title": "vi.wikipedia.org", "url": "https://vertexaisearch.cloud.google.com/a"},
                       {"title": "https://example.org/b", "url": "https://example.org/b"}]


def test_extract_without_grounding_has_no_sources():
    assert extract(SimpleNamespace(text="x", candidates=[SimpleNamespace(grounding_metadata=None)])) == ("x", [])
    assert extract(SimpleNamespace(text="x", candidates=None)) == ("x", [])


def test_extract_refuses_an_empty_answer():
    with pytest.raises(SearchFailed, match="no text"):
        extract(response("   ", []))
    with pytest.raises(SearchFailed, match="no text"):
        extract(SimpleNamespace(text=None, candidates=None))


def test_searcher_uses_the_key_of_each_call_and_wraps_api_errors():
    seen = []

    class FakeModels:
        def __init__(self, key):
            self.key = key

        def generate_content(self, model, contents, config):
            seen.append((self.key, model, contents[0]))
            if self.key == "bad":
                raise RuntimeError("API key not valid AIza-should-not-leak")
            return response("ok", [("t", "https://x.org")])

    factory = lambda key, timeout_ms: SimpleNamespace(models=FakeModels(key))
    s = GeminiSearcher(model="gemini-test", timeout_seconds=7, client_factory=factory)
    assert s.search("k1", "Lý Thường Kiệt") == ("ok", [{"title": "t", "url": "https://x.org"}])
    assert s.search("k2", "Ngô Quyền")[0] == "ok"
    assert [(k, m) for k, m, _ in seen] == [("k1", "gemini-test"), ("k2", "gemini-test")]
    assert "Lý Thường Kiệt" in seen[0][2]
    with pytest.raises(SearchFailed) as e:
        s.search("bad", "q")
    assert "AIza" not in str(e.value) and "RuntimeError" in str(e.value)

    class ApiError(Exception):
        code = 400

    def failing(key, timeout_ms):
        def gen(**kw):
            raise ApiError("API key not valid: AIza-x")
        return SimpleNamespace(models=SimpleNamespace(generate_content=gen))

    with pytest.raises(SearchFailed, match="^web search failed: ApiError 400$"):
        GeminiSearcher(model="m", timeout_seconds=1, client_factory=failing).search("AIza-x", "q")

    class ClientError(Exception):  # google.genai.errors.APIError: .message is Google's own text from the response body
        code = 404

        def __init__(self, request_echo, message):
            super().__init__(request_echo)
            self.message = message

    def retired(key, timeout_ms):
        def gen(**kw):
            raise ClientError("POST ...?key=AIza-x", "This model models/m is no longer available to new users. " + "x" * 300)
        return SimpleNamespace(models=SimpleNamespace(generate_content=gen))

    with pytest.raises(SearchFailed) as e:
        GeminiSearcher(model="m", timeout_seconds=1, client_factory=retired).search("AIza-x", "q")
    assert str(e.value).startswith("web search failed: ClientError 404: This model models/m is no longer available")
    assert "AIza" not in str(e.value) and len(str(e.value)) < 260


# ---- handler over a real CTE1 server ------------------------------------------------------------

class FakeSearcher:
    def __init__(self, fail=False):
        self.fail, self.calls = fail, []

    def search(self, api_key, query):
        self.calls.append((api_key, query))
        if self.fail:
            raise SearchFailed("web search failed: ServerError")
        return f"Kết quả cho {query}", [{"title": "Wikipedia", "url": "https://vi.wikipedia.org/wiki/X"}]


@pytest.fixture
def service(registry):
    servers = []

    def make(values, searcher):
        client, _ = registry(values)
        srv = serve("127.0.0.1", 0, MAX, SearchHandler(client, searcher, max_query_chars=50))
        servers.append(srv)
        return lambda payload, t=MessageType.SEARCH_REQ: request("127.0.0.1", srv.port, Frame(t, uuid.uuid4(), payload), MAX, 5)

    yield make
    for s in servers:
        s.close()


def test_search_returns_text_and_sources(service):
    fake = FakeSearcher()
    call = service({"GEMINI_API_KEY": "AIza-1"}, fake)
    r = call({"query": "Trần Hưng Đạo"})
    assert r.type == MessageType.SEARCH_RES
    assert r.payload == {"text": "Kết quả cho Trần Hưng Đạo", "sources": [{"title": "Wikipedia", "url": "https://vi.wikipedia.org/wiki/X"}]}
    assert fake.calls == [("AIza-1", "Trần Hưng Đạo")]


def test_unset_key_is_unavailable_with_the_fix_and_gemini_is_not_called(service):
    fake = FakeSearcher()
    r = service({"GEMINI_API_KEY": None}, fake)({"query": "x"})
    assert r.type == MessageType.ERROR and r.payload["code"] == "unavailable"
    assert r.payload["message"] == "GEMINI_API_KEY is not set in secret-registry-service (set it: scripts/registry.sh set GEMINI_API_KEY)"
    assert fake.calls == []


def test_registry_refusal_and_gemini_failure_are_unavailable(service):
    r = service({"GEMINI_API_KEY": "!forbidden"}, FakeSearcher())({"query": "x"})
    assert r.payload["code"] == "unavailable" and "refused GEMINI_API_KEY" in r.payload["message"]
    r = service({"GEMINI_API_KEY": "AIza-1"}, FakeSearcher(fail=True))({"query": "x"})
    assert r.payload == {"code": "unavailable", "message": "web search failed: ServerError"}


def test_bad_requests(service):
    call = service({"GEMINI_API_KEY": "AIza-1"}, FakeSearcher())
    for payload in ({}, {"query": 5}, {"query": "   "}, {"query": "x" * 51}):
        r = call(payload)
        assert r.type == MessageType.ERROR and r.payload["code"] == "bad_request", payload
    r = call({"texts": ["a"]}, MessageType.EMBED_REQ)
    assert r.payload["code"] == "bad_request"


def test_a_changed_key_is_used_on_the_next_call(registry):
    values = {"GEMINI_API_KEY": "old"}
    client, _ = registry(values)
    fake = FakeSearcher()
    h = SearchHandler(client, fake, max_query_chars=50)
    sent = []
    h(Frame(MessageType.SEARCH_REQ, uuid.uuid4(), {"query": "a"}), sent.append)
    values["GEMINI_API_KEY"] = "new"
    h(Frame(MessageType.SEARCH_REQ, uuid.uuid4(), {"query": "b"}), sent.append)
    assert [k for k, _ in fake.calls] == ["old", "new"]


# ---- settings -----------------------------------------------------------------------------------

def test_settings_come_from_config_without_defaults(tmp_path):
    p = tmp_path / "config.json"
    p.write_text('{"protocol":{"maxPayloadBytes":1024},"search":{"host":"127.0.0.1","port":7200,"model":"gemini-x",'
                 '"timeoutSeconds":20,"maxQueryChars":300},"secretRegistry":{"host":"127.0.0.1","port":7400,"timeoutSeconds":5}}')
    s = load_settings(Config.load(str(p), {"SEARCH_HOST": "0.0.0.0"}))
    assert (s.host, s.port, s.model, s.timeout_seconds, s.max_query_chars, s.registry_port) == ("0.0.0.0", 7200, "gemini-x", 20.0, 300, 7400)
    p.write_text('{"protocol":{"maxPayloadBytes":1024},"search":{"host":"h","port":7200}}')
    with pytest.raises(ConfigError, match="search.model"):
        load_settings(Config.load(str(p), {}))
