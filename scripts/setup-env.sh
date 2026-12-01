#!/usr/bin/env bash
# Creates or completes .env (secrets only, docs/configuration.md) for `docker compose`, which reads it itself.
#   scripts/setup-env.sh            # interactive: also asks for the optional LLM / Gemini keys
#   scripts/setup-env.sh --no-input # only the required secrets (CI, scripts)
# - Required passwords that are missing get a random value (openssl rand -hex 24).
# - Existing values are never changed: MySQL keeps the passwords it was initialised with in its volume, so
#   rotating them means changing them in MySQL too (or `docker compose down -v`, which deletes the data).
# - Values are never printed; the file is chmod 600.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="${ENV_FILE:-$ROOT/.env}"
REQUIRED=(MYSQL_ROOT_PASSWORD DB_APP_RW_PASSWORD DB_CHAT_RO_PASSWORD REDIS_PASSWORD)
OPTIONAL=(LLM_BASE_URL LLM_API_KEY GEMINI_API_KEY)   # chat-service / search-service (0.2.0)

interactive=1
[[ "${1:-}" == "--no-input" ]] && interactive=0
[[ -t 0 ]] || interactive=0

command -v openssl >/dev/null || { printf '\033[31mopenssl is required\033[0m\n' >&2; exit 1; }

umask 077
touch "$ENV_FILE"
chmod 600 "$ENV_FILE"

has_key() { grep -qE "^$1=.+" "$ENV_FILE"; }
add_key() { [[ -s "$ENV_FILE" && -n "$(tail -c1 "$ENV_FILE")" ]] && echo >> "$ENV_FILE"; printf '%s=%s\n' "$1" "$2" >> "$ENV_FILE"; }

for key in "${REQUIRED[@]}"; do
  if has_key "$key"; then
    echo "  kept      $key"
  else
    add_key "$key" "$(openssl rand -hex 24)"
    echo "  generated $key"
  fi
done

for key in "${OPTIONAL[@]}"; do
  if has_key "$key"; then
    echo "  kept      $key"
  elif (( interactive )); then
    if [[ "$key" == *_KEY ]]; then
      read -r -s -p "  $key (Enter to skip): " value; echo
    else
      read -r -p "  $key (Enter to skip): " value
    fi
    if [[ -n "$value" ]]; then add_key "$key" "$value"; echo "  saved     $key"; else echo "  skipped   $key"; fi
  else
    echo "  missing   $key (optional, needed for the chat)"
  fi
done

echo "Wrote $ENV_FILE (values not shown). Next: docker compose up --build -d --wait"
