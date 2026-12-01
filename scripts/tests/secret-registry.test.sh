#!/usr/bin/env bash
# End-to-end check of secret-registry-service (ADR 0018) and chat-service (#26) on a throwaway Compose project
# with no .env.
# Local only (heavy: builds every image). Usage: scripts/tests/secret-registry.test.sh
#   HF_CACHE_VOLUME=<existing volume>  reuse a downloaded bge-m3 model instead of fetching ~2 GB again
#   KEEP=1                             leave the stack running afterwards
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$root"
work="$(mktemp -d)"
export COMPOSE_PROJECT_NAME="cte-secrets-test-$$"
export COMPOSE_DISABLE_ENV_FILE=1   # prove that nothing comes from .env
P="$COMPOSE_PROJECT_NAME"

# test double for the owner's LLM server: search_figures → scroll_to (first hit) → Final Answer quoting the question
# and the search observation (the question is echoed so a browser check can see HTML in an answer stay inert, CH-16)
cat >"$work/fake_llm.py" <<'PY'
import json
from http.server import BaseHTTPRequestHandler, HTTPServer

class H(BaseHTTPRequestHandler):
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        users = [m["content"] for m in body["messages"] if m["role"] == "user"]
        observations = [u[len("Observation:"):].strip() for u in users if u.startswith("Observation:")]
        question = [u for u in users if not u.startswith("Observation:")][-1]
        if not observations:
            out = 'Thought: t\nAction: search_figures\nAction Input: {"query": "vị tướng ba lần đánh thắng quân Nguyên Mông"}'
        elif len(observations) == 1 and observations[0].startswith('{"results":[{'):
            out = 'Thought: t\nAction: scroll_to\nAction Input: {"id": %d}' % json.loads(observations[0])["results"][0]["id"]
        else:
            out = "Thought: xong\nFinal Answer: Bạn hỏi: " + question + "\n\n" + observations[0][:3000]
        data = json.dumps({"choices": [{"message": {"role": "assistant", "content": out}}]}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

HTTPServer(("0.0.0.0", 8000), H).serve_forever()
PY
# sends one CHAT_SUBMIT to chat-service and prints every reply frame as JSON (runs in the search-service image)
cat >"$work/ask.py" <<'PY'
import json, sys, uuid
from cte_protocol import Frame, MessageType, stream
frame = Frame(MessageType.CHAT_SUBMIT, uuid.uuid4(), {"username": "e2e", "text": sys.argv[1], "history": []})
for f in stream("chat-service", 7100, frame, 1048576, 120.0):
    print(json.dumps({"type": f.type.name, **f.payload}, ensure_ascii=False))
PY
cat >"$work/override.yaml" <<YAML
services:
  fake-llm:
    image: ${P}-search-service
    profiles: ["test"]
    entrypoint: ["python", "/fake_llm.py"]
    volumes:
      - $work/fake_llm.py:/fake_llm.py:ro
YAML
if [[ -n "${HF_CACHE_VOLUME:-}" ]]; then
  printf 'volumes:\n  hf-cache:\n    external: true\n    name: %s\n' "$HF_CACHE_VOLUME" >>"$work/override.yaml"
fi
export COMPOSE_FILE="$root/compose.yaml:$work/override.yaml"

cleanup() {
  if [[ -z "${KEEP:-}" ]]; then
    docker compose --profile test down -v --remove-orphans >/dev/null 2>&1 || true
  fi
  rm -rf "$work"
}
trap cleanup EXIT

fails=0
pass() { printf '\033[32mPASS\033[0m %s\n' "$1"; }
fail() { printf '\033[31mFAIL\033[0m %s\n' "$1"; fails=$((fails + 1)); }
check() { local name="$1"; shift; if "$@"; then pass "$name"; else fail "$name"; fi; }
has_hex64() { grep -Eq '[0-9a-f]{64}' <<<"$1"; }
file_hash() { docker run --rm --entrypoint sh -v "${P}_secret-registry-data:/d:ro" "${P}-redis" -c 'sha256sum /d/secrets.enc' | cut -c1-64; }
child() { docker compose run --rm -T --no-deps --use-aliases --entrypoint secret-env chat-service "$@" </dev/null; }
ask() { docker compose exec -T search-service python - "$1" <"$work/ask.py"; }

echo "== up (no .env)"
docker compose up --build -d --wait
check "SR-01 whole stack healthy on generated passwords" \
  curl -fsS -o /dev/null http://localhost:8080/api/dataset-version
figures="$(curl -fsS "http://localhost:8080/api/figures?limit=3" || true)"
check "SR-01 figures served (MySQL as app_rw)" grep -q '"items"' <<<"$figures"

show="$(scripts/registry.sh show)"
echo "$show"
check "SR-02 passwords generated, LLM/Gemini left unset" \
  bash -c '[[ $(grep -c " set " <<<"$1") == 4 && $(grep -c "(not set)" <<<"$1") == 3 ]]' _ "$show"
if has_hex64 "$show"; then fail "SR-03 show never prints a secret"; else pass "SR-03 show never prints a secret"; fi
check "SR-04 data file is encrypted (CTER header, no key names)" bash -c \
  "docker run --rm --entrypoint sh -v ${P}_secret-registry-data:/d:ro ${P}-redis -c 'head -c4 /d/secrets.enc | grep -q CTER && ! grep -q PASSWORD /d/secrets.enc'"

before="$(file_hash)"
docker compose up -d --wait >/dev/null 2>&1
after="$(file_hash)"
check "SR-05 second up regenerates nothing" test -n "$before" -a "$before" = "$after"

check "SR-06 server mounts both volumes read-only" bash -c \
  "[[ \$(docker inspect ${P}-secret-registry-service-1 --format '{{range .Mounts}}{{if eq .Type \"volume\"}}{{.RW}} {{end}}{{end}}') == 'false false ' ]]"

out="$(docker compose exec -T web secret-env X=MYSQL_ROOT_PASSWORD -- true 2>&1 </dev/null || true)"
if grep -q "refused MYSQL_ROOT_PASSWORD for this service" <<<"$out" && ! has_hex64 "$out"; then
  pass "SR-07 web may not read MYSQL_ROOT_PASSWORD (clear error, no value)"
else
  fail "SR-07 web may not read MYSQL_ROOT_PASSWORD (clear error, no value): $out"
fi

out="$(child LLM_API_KEY -- true 2>&1 || true)"
check "SR-08 unset secret stops the reader with a clear line" \
  grep -q "Secret LLM_API_KEY is not set in secret-registry-service (set it: scripts/registry.sh set LLM_API_KEY)" <<<"$out"

started="$(docker inspect "${P}-secret-registry-service-1" --format '{{.State.StartedAt}}')"
printf 'sk-test_value-123\n' | scripts/registry.sh set LLM_API_KEY
check "SR-09 value set by the owner is served without restarting the registry" \
  bash -c 'docker compose run --rm -T --no-deps --use-aliases --entrypoint secret-env chat-service LLM_API_KEY -- sh -c "[ \"\$LLM_API_KEY\" = sk-test_value-123 ]" </dev/null'
check "SR-09 registry was not restarted" \
  bash -c '[[ "$1" == "$(docker inspect '"${P}"'-secret-registry-service-1 --format "{{.State.StartedAt}}")" ]]' _ "$started"

out="$(printf 'abc\n' | scripts/registry.sh set MYSQL_ROOT_PASSWORD 2>&1 || true)"
check "SR-10 generated passwords cannot be set" grep -q "generated by secret-registry-init" <<<"$out"
out="$(printf 'ftp://x\n' | scripts/registry.sh set LLM_BASE_URL 2>&1 || true)"
check "SR-10 invalid values are refused" grep -q "LLM_BASE_URL must be" <<<"$out"

out="$(ask "Thêm Nguyễn Văn A vào timeline" 2>&1 || true)"
check "CH-08 write request gets the fixed refusal" grep -q '"type": "CHAT_DONE", "markdown": "Hiện tại bạn chưa có quyền thêm hoặc sửa thông tin danh nhân."' <<<"$out"
out="$(ask "Trần Hưng Đạo là ai?" 2>&1 || true)"
check "CH-11 chat without LLM_BASE_URL answers unavailable" grep -q '"code": "unavailable", "message": "Chatbot tạm thời không khả dụng"' <<<"$out"
check "CH-11 chat-service log names the missing key" bash -c \
  'docker compose logs chat-service 2>&1 | grep -q "LLM_BASE_URL is not set in secret-registry-service (set it: scripts/registry.sh set LLM_BASE_URL)"'

docker compose --profile test up -d fake-llm >/dev/null 2>&1
printf 'http://fake-llm:8000/v1\n' | scripts/registry.sh set LLM_BASE_URL
out="$(ask "Vị tướng nào ba lần đánh thắng quân Nguyên?" 2>&1 || true)"
echo "$out" | cut -c1-200
check "CH-05 ReAct loop over MySQL (chat_ro) + bge-m3 finds Trần Hưng Đạo without the name" \
  bash -c 'grep -q "\"Đang tìm trong dữ liệu…\"" <<<"$1" && grep "\"CHAT_DONE\"" <<<"$1" | grep -q "Trần Hưng Đạo"' _ "$out"
check "CH-03 scroll_to for the card found in the same answer" grep -q '"event": "action", "figureId": 198' <<<"$out"
check "CH-05 semantic part ran (no keyword-only note)" bash -c '! grep -q "Chỉ tìm theo từ khoá" <<<"$1"' _ "$out"

docker compose restart web secret-registry-service >/dev/null 2>&1
docker compose up -d --wait >/dev/null 2>&1
check "SR-11 secrets survive a restart (web healthy again)" \
  curl -fsS -o /dev/null http://localhost:8080/api/dataset-version

if [[ $fails -gt 0 ]]; then
  printf '\033[31m%d check(s) failed\033[0m\n' "$fails"; exit 1
fi
printf '\033[32mall checks passed\033[0m\n'
