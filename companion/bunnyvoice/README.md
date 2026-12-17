# BunnyVoice text gateway

Small Node 24 service, no npm dependencies. The watch turns speech into text, posts it here, gets a short Friend reply as text, and speaks it locally.

## Status and safety

- Built at the owner's request for a simple cloud brain without waiting for OpenAI Zero Data Retention (ZDR) approval. `docs/specs/2026-12-17-bunnyvoice.md` requires ZDR approval before child traffic. **That gate is not met by this service.** Treat it as adult and family-pilot only until ZDR is verified or the owner accepts the risk in writing.
- Safeguards built in: `store:false` on every provider call, text only (no audio), at most 6 prior turns, no names, device ids, tokens, IPs or timestamps sent upstream, moderation on input and reply, fixed child-safe system prompt, nothing written to disk, logs carry no content.
- OpenAI may still retain abuse-monitoring data under default terms. `store:false` does not equal ZDR.
- Fail closed: moderation or provider failure returns a canned fallback with `fallback:true`, never the raw model text.
- Not verified: no real OpenAI call has been made. First deploy needs an adult smoke test.

## API

`POST /v1/talk` with `Authorization: Bearer <token>`

```json
{"text":"hello friend","friend":"sprout","context":[{"role":"user","text":"hi"},{"role":"assistant","text":"Hello!"}]}
```

- `text` 1–300 chars, `friend` matches `[a-z0-9_-]{1,32}`, `context` optional, up to 6 turns of `user|assistant`, 300 chars each.
- Reply `{"text":"...","mood":"idle|happy|surprised|thinking"}`, text at most 240 chars.
- Provider failure: `{"text":"...","mood":"idle","fallback":true}` with HTTP 200. The watch should then use local speech.
- Moderated content: a kind redirect, `mood:"idle"`, no `fallback`.
- Errors: `{"error":"unauthorized|rate_limited|daily_cap|bad_request|too_large|method_not_allowed|not_found|internal"}` with 401/429/429/400/413/405/404/500. Never echoes input or secrets.

`GET /healthz` returns `{"ok":true}`.

```sh
curl -s -X POST http://127.0.0.1:8789/v1/talk \
  -H "authorization: Bearer $(cat /etc/bunnyvoice/token)" \
  -H 'content-type: application/json' \
  -d '{"text":"hello friend","friend":"sprout"}'
curl -s http://127.0.0.1:8789/healthz
```

## Environment

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | `8789` | Listens on 127.0.0.1 only |
| `BUNNYVOICE_PROVIDER` | `mock` | `mock` or `openai` |
| `BUNNYVOICE_TOKEN_FILE` | required | File with bearer token(s), one per line. Compared in constant time |
| `BUNNYVOICE_OPENAI_KEY_FILE` | required for openai | File with the API key. Never read from env text, never logged |
| `BUNNYVOICE_MODEL` | none | Required for openai. Set from the project's allowed model list. The placeholder `SET-BUNNYVOICE_MODEL-FROM-ALLOWED-LIST` is refused |
| `BUNNYVOICE_MODERATION_MODEL` | `omni-moderation-latest` | Moderation model |
| `BUNNYVOICE_RATE_PER_MIN` | `20` | Per token |
| `BUNNYVOICE_DAILY_CAP` | `300` | Requests per UTC day, in-memory counter, resets on restart |
| `BUNNYVOICE_MAX_OUTPUT_TOKENS` | `100` | Provider output cap |
| `BUNNYVOICE_TEMPERATURE` | `0.7` | |

Provider calls: 8 s timeout, one retry on timeout, network error, 429 or 5xx.

## Tests

```sh
cd companion/bunnyvoice && node --test gateway.test.mjs
```

No network, no key, no install. A fake OpenAI HTTP server covers auth, rate limit, daily cap, input and reply caps, redaction in logs and errors, moderation block (input and reply), retry, timeout, fallback, and the exact request shape sent upstream.

Local smoke with the mock provider:

```sh
umask 077; echo smoke-token > /tmp/bv-token
BUNNYVOICE_TOKEN_FILE=/tmp/bv-token node main.mjs &
curl -s -X POST 127.0.0.1:8789/v1/talk -H 'authorization: Bearer smoke-token' -d '{"text":"hello","friend":"sprout"}'
```

## Deploy runbook (owner or Firstmate)

1. `useradd --system --no-create-home --shell /usr/sbin/nologin bunnyvoice`
2. Copy `main.mjs gateway.mjs providers.mjs package.json` to `/opt/bunnyvoice/` (root-owned, world-readable).
3. `install -d -m 0750 -o root -g bunnyvoice /etc/bunnyvoice`
4. The key currently lives at `/root/secrets/bunnyvoice-openai-key`. Copy it root-only:
   `install -m 0640 -o root -g bunnyvoice /root/secrets/bunnyvoice-openai-key /etc/bunnyvoice/openai-key`
5. Make a token: `head -c 32 /dev/urandom | base64 | tr -d '\n' | install -m 0640 -o root -g bunnyvoice /dev/stdin /etc/bunnyvoice/token`
6. `install -m 0640 -o root -g bunnyvoice deploy/production.env.example /etc/bunnyvoice/production.env`, then set `BUNNYVOICE_MODEL`.
7. `install -m 0644 deploy/bunnyvoice.service /etc/systemd/system/`, `systemctl daemon-reload`, `systemctl enable --now bunnyvoice`.
8. Caddy: add `deploy/Caddyfile.example` (host `bunnyvoice.example.invalid`, same pattern as BunnyTalk), reload Caddy. Keep body logging off.
9. Adult smoke test with curl before any watch build points at it.

Rollback: `systemctl disable --now bunnyvoice`. The watch falls back to local speech.
