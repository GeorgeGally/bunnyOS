#!/usr/bin/env bash
# One-line gateway check: GET /healthz, then a POST /v1/talk with a harmless adult test sentence.
#   tools/voice/check-gateway.sh <token-file> [base-url]
# base-url defaults to $BUNNYVOICE_URL, then http://127.0.0.1:8789. The token is read from the file
# and never printed. Exit 0 only if both calls succeed.
set -uo pipefail
token_file="${1:?usage: check-gateway.sh <token-file> [base-url]}"
base="${2:-${BUNNYVOICE_URL:-http://127.0.0.1:8789}}"
base="${base%/}"
tmp="$(mktemp)"; trap 'rm -f "$tmp"' EXIT
[[ -r "$token_file" ]] || { echo "FAIL cannot read token file"; exit 2; }
token="$(head -n1 "$token_file" | tr -d '\r\n')"
health="$(curl -s -m 10 -o /dev/null -w '%{http_code}' "$base/healthz")"
talk="$(curl -s -m 20 -o "$tmp" -w '%{http_code}' -X POST "$base/v1/talk" -H "authorization: Bearer $token" -H 'content-type: application/json' -d '{"text":"hello friend","friend":"sprout"}')"
reply="$(head -c 120 "$tmp" 2>/dev/null)"
if [[ "$health" == 200 && "$talk" == 200 ]]; then echo "OK healthz=$health talk=$talk $reply"; else echo "FAIL healthz=$health talk=$talk"; exit 1; fi
