# BunnyVoice text gateway

Small Node 24 service, no npm dependencies. The watch turns speech into text, posts it here, gets a short Friend reply (or a whole bedtime story) as text, and speaks it locally.

## Status and safety

- Built at the owner's request for a simple cloud brain without waiting for OpenAI Zero Data Retention (ZDR) approval. `docs/specs/2026-12-17-bunnyvoice.md` requires ZDR approval before child traffic. **That gate is not met by this service.** Treat it as adult and family-pilot only until ZDR is verified or the owner accepts the risk in writing.
- Safeguards built in: `store:false` on every provider call, text only (no audio), at most 6 prior turns, no device ids, tokens, IPs, clock times or time zones sent upstream (only today's date), no names beyond what the child says and what the parent lets the Friend call them (`names`), moderation on input and reply, fixed child-safe system prompt, logs carry no content.
- **Parent copy.** The owner (parent) requires a copy of every conversation. It is kept in an encrypted SQLite database, see "Conversation copy" below. The same database holds the facts under "What Friend knows" and the emergency contact. Nothing else is written to disk.
- OpenAI may still retain abuse-monitoring data under default terms. `store:false` does not equal ZDR.
- Caring path: when a child's words point to self-harm, being hurt, feeling very sad or unsafe, a stranger asking to meet, or a secret from grown-ups, the gateway skips the model and the "something fun" deflection and answers with a fixed warm reply that says they matter and to tell mum, dad or a teacher right now (never methods or advice about harm). It works even when the provider is down. Moderation self-harm categories take the same path. Violence, weapons and other unsuitable topics keep the deflection.
- Parent flag labels (`category` on a turn, shown on BunnyTalk's Friend chats page): `safety: wellbeing` and `safety: secrets` (strong), `safety: feelings` (anger at a sibling, calm reply, mild), `safety: adult topic` (sexual, undressed-picture, cigarette/alcohol questions: answered safely and flagged), `safety: unsuitable` (moderation or reply replaced by the deflection).
- Fail closed: moderation or provider failure returns a canned fallback with `fallback:true`, never the raw model text.
- Not verified: no real OpenAI call has been made. First deploy needs an adult smoke test.

## API

`POST /v1/talk` with `Authorization: Bearer <token>`

```json
{"text":"hello friend","friend":"sprout","context":[{"role":"user","text":"hi"},{"role":"assistant","text":"Hello!"}],"names":["Nicky"],"today":{"date":"2026-12-17","weekday":"Thursday","timezone":"Etc/UTC"}}
```

- `text` 1–300 chars, `friend` matches `[a-z0-9_-]{1,32}`, `context` optional, up to 6 turns of `user|assistant`, 300 chars each (longer `assistant` turns are cut, not refused).
- `occasion` optional: the special day the watch is dressed for, one of `birthday`, `christmas`, `festive`, `newyear`, `easter`, `halloween`, `valentines`. It adds a short fixed note to the prompt so the Friend can chat about the day; no date, age or name is sent with it. An unknown word is left out, not refused.
- `names` optional: what the parent lets the Friend call the child, main name first, up to 3 of 24 letters, spaces, hyphens or apostrophes. Odd ones are left out, not refused. They go into the prompt, so "What's my name?" is answered; they are never logged or kept as facts. A reply that says the name is in the parent copy and goes to the speech provider like any other.
- `today` optional: the watch's own date, weekday and time zone, sent with every question. The date goes into the prompt as "Today is Thursday, 17 December 2026". If the date makes no sense or does not fall on that weekday, the server's clock in that time zone is used; if that is odd too, it is left out, not refused. The time zone stays on the gateway. Common countdowns ("how many sleeps until Christmas") never get here: the watch answers them itself.
- Reply `{"text":"...","mood":"idle|happy|surprised|thinking"}`, text at most 240 chars, or 4000 when the child asks for a story.
- Music: when the child asks to hear something, the reply also has `"action":{"type":"play","query":"..."}` (query at most 80 chars, empty for any song). `play` and `show_place` are the only actions. The watch looks for it among its own songs and answers itself; `text` is only for a watch that does not know the action. The gateway never learns which songs there are, or whether one played.
- Places: when the child asks where a place is, the reply also has `"action":{"type":"show_place","place":"Bali"}` (a name of at most 60 chars, never coordinates). The watch looks the name up in its own table, says what it is and turns its globe to it, or says it does not know it; `text` is only for a watch that does not know the action. Most such questions never get here: the watch understands "where is Bali" itself.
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

## Conversation copy for the parent

- Where: `/var/lib/bunnyvoice/conversations.sqlite` (dir mode 0700, owned by `bunnyvoice`). One row per turn.
- What is stored per turn: time, friend id, child text, reply text, mood, whether moderation flagged it, whether the reply was replaced by the kind redirect, whether the provider failed (fallback). Content fields are sealed with AES-256-GCM (row id as AAD) using the key in `BUNNYVOICE_DATA_KEY_FILE` (64 hex chars, like BunnyTalk's `BUNNY_KEY`). Only id, time, the flagged bit and the learned bit are plaintext. `secure_delete` is on.
- If a turn cannot be stored, the child gets the canned fallback, not a model reply.
- Retention: 90 days by default, purged hourly, at start and on every read. Change with `PUT /v1/parent/retention {"days":N}` (1–365). Back up the data key separately: without it the copy is unreadable.
- Not stored: the original text of a reply that moderation replaced, prior-turn context (each turn is stored on its own), tokens, IPs, device ids.
- Parent endpoints use a separate bearer token (`BUNNYVOICE_PARENT_TOKEN_FILE`, must differ from the child token). The child token gets 401 on every `/v1/parent/*` route and the parent token cannot call `/v1/talk`.

| Route | Result |
|---|---|
| `GET /v1/parent/conversations?since=<ms>&limit=<1-200>` | `{conversations:[...],retentionDays}` newest first |
| `GET /v1/parent/flagged?since=&limit=` | Same, flagged or replaced turns only |
| `DELETE /v1/parent/conversations/<id>` | `{ok:true}` or 404 |
| `GET` / `PUT /v1/parent/retention` | `{days}` |

A turn is `{id,created,friend,child,reply,mood,flagged,replaced,fallback,category?}`.

**How the parent reads it:** BunnyTalk's parent web app has a Friend chats tab (speech bubble icon, between Talk and Settings). It lists chats newest first, flagged ones marked, with All and Flagged filters and tap-twice delete. BunnyTalk reads the gateway server to server over loopback with the parent token, so the parent token never reaches a browser. Set `BUNNYVOICE_GATEWAY_URL` and `BUNNYVOICE_PARENT_TOKEN_FILE` in BunnyTalk's `production.env` (the same parent token file contents as the gateway, readable by the `bunnytalk` user). Without them the tab shows "Friend chats are not connected".

Do not expose `/v1/parent/*` through Caddy. The Caddy snippet routes only `/v1/talk` and `/healthz`.

## The soul every Friend shares

`SOUL.md` is the personality of every Friend: how it talks to a small child, how it plays and how it cares. It is plain text for the model and the only copy. `soul.mjs` reads it once at start-up, so edit it and restart the gateway to change how the Friends talk. The gateway refuses to start when it is missing, empty or over 800 words, because it goes out with every question.

`systemPrompt` in `providers.mjs` puts the prompt together: the rules (`SYSTEM_PROMPT`), then the soul, then the character sheet, then the date, names, special day and facts. The soul is told that the rules always win. It never touches the checks in `gateway.mjs`: the caring path, moderation of question and reply, and the personal-details filter run as before, whatever the soul says. Keep real names, places and anything about a real child out of it.

## Who each Friend is

`characters.mjs` holds one fixed character sheet for each of the ten Friends the watch can send as `friend` (`bunny`, `hopper`, `cat`, `bear`, `wolf`, `cub`, `calico`, `pear`, `sprout`, `fox`): an age, a home, a short backstory, a best friend, a favourite food, colour, game and song, a funny quirk, a silly fear, a dream, a talent, a lucky charm, its own way of talking, one or two catchphrases and a few little stories. Each is 120 to 250 words, and only the sheet of the Friend being talked to goes into the system prompt. It is all fiction about the character, with invented names only, and none of it is the child's data.

The system prompt (`PLAY_RULES` in `providers.mjs`) tells the Friend to play along when a child asks about it ("how fast can you run", "how old are you", "where do you sleep"), to answer in a cheerful child-sized way and, when it fits, to ask a friendly question back. No Friend offers, starts or asks to play a game; it answers when the child brings one up. It never answers "I do not run" or says it is an AI. It also never says it is a human or a real person, never says it can see or find the child, never says it is lonely or asks the child to come back, and when sincerely asked whether it is real it says "I am your friend who lives in your watch!".

The question back is never the child's age, name, home or school. If the model asks the child's own question back anyway ("I am six! How old are you?"), the gateway drops that one sentence and keeps the answer. Any other ask for personal details still replaces the whole reply.

## Emergency contact

One grown-up's name and phone number, so a child who is lost can ask the Friend for it. Only a parent sets it, in BunnyTalk under Settings, **Emergency contact**. A number the child says is always refused and never kept (`tell` below).

- `contact.mjs` hears it in the gateway, before any provider call, and answers with fixed lines: `lost` ("I'm lost", "I can't find my mommy", "I need help") and `number` ("what is mommy's number") say the number one figure at a time in small groups, twice, and then to tell a grown-up and call for help if in danger. `private` (a game, somebody else's grown-up, somebody else asking) and `tell` never say it. With nothing set the Friend says that a grown-up can set it up.
- It answers when the provider is down and past the daily cap. It does need the gateway: a watch with no internet cannot say the number.
- The contact is sealed with the data key in the `meta` table. It is never logged, and the parent copy of the chat says "Said the emergency contact number." instead. A lost child is flagged `safety: lost or needs help`.
- It never goes to the model or to moderation: `withoutNumber` takes it out of everything sent to the provider, including what the watch sends back as earlier turns. `POST /v1/speak` answers 502 for a line with the number in it, so the watch says that line with its own offline voice and the speech provider never gets it.
- The gateway cannot tell who is speaking. Anyone holding the watch who asks the way a child would is told the number.

| Route (parent token) | Result |
|---|---|
| `GET /v1/parent/contact` | `{contact:{name,number}}`, or `{contact:null}` |
| `PUT /v1/parent/contact` `{"name":"Mommy","number":"555-0100"}` | `{contact}`, or 400 `bad_contact`. Name: 24 letters, spaces, hyphens or apostrophes. Number: 6 to 15 digits, `+`, spaces, dots, dashes and brackets allowed |
| `DELETE /v1/parent/contact` | `{contact:null}` |

## What Friend knows

Asked for by the owner on 2026-12-18 (the plan's BV5 "optional preference memory"). After a child has the answer, the turn goes to one small extraction call to the chat model, which returns a short list of facts. What passes the checks in `memory.mjs` and then moderation is kept, and the facts that matter go into the system prompt of later conversations.

- Kept: people and their favourites, likes, dislikes, hobbies, games and shows, school subjects, pets, toys, food, feelings about things, the day or month of a birthday, and broad places somebody lives in, comes from, has been or wants to go (a country, island, region or city by name). One short sentence each, with a category (`family`, `pets`, `food`, `places`, `hobbies`, `toys`, `birthdays`, `school`, `feelings`, `other`) and whom it is about (`child`, `mum`, `dad`, or the word or first name the child used).
- At most 200 per child; the one not told for longest goes first. The same thing told again is merged: a new answer replaces the old one, and the fuller telling wins.
- At most 40 go into one prompt: those the question touches, then the newest of every category in turn.
- Never kept, whatever the model proposes: street addresses, villages, neighbourhoods and buildings, which school, class or teacher, phone numbers, emails, passwords, codes, secrets, surnames and full names, the child's own name, ages and birth years, work, money, health, routines, meetings. The thing itself must have been said by the child, or asked by the Friend and answered with yes or no. Nothing is learned from a flagged or replaced turn.
- Sealed with the data key like a turn, in the `facts` table; only id, times and the owner are plaintext. Never logged. Kept until a parent deletes them; chat retention does not touch them, and deleting a chat does not delete a fact learned from it.
- Facts belong to a child token: the first line of the token file is one child and stays so when that line is replaced; every further line is another.
- `POST /v1/talk` may carry an `id` (8 to 64 letters, digits or dashes). The same `id` from the same token within a minute gets the first answer again: one model call, one parent copy. The watch uses it to ask again after a lost connection.
- Questions and commands with nobody in them ("why is the sky blue") cost no extraction call. If the call fails, plain rules catch the common sentences and the turn stays open for the next point.
- **Learn from past chats** is started by a parent. It reads the stored turns nothing was learned from yet, oldest first, 20 to a model call, and leaves out flagged, replaced and unsuitable ones. Stored chat text goes to the same provider again, with `store:false`. An old chat never replaces something told or corrected later, and a fact deleted from a chat that was already read does not come back. **Forget everything** clears that mark, so a parent can start over. A plaintext `learned` bit per turn keeps track; a database from before gains the column at start. Turns stored before 2026-12-18 do not say which child they belong to and count for the first one.

| Route (parent token) | Result |
|---|---|
| `GET /v1/parent/facts` | `{facts:[{id,created,updated,text,category,about}],max,learning}` newest first. `learning` is `{running,done,total,found,failed}`: counts of chats and new facts |
| `POST /v1/parent/facts/learn` `{"names":[...]}` | Starts learning from past chats: `{learning}` at once, the work goes on in the background. `names` optional, as in `/v1/talk` |
| `PUT /v1/parent/facts/<id>` `{"text":"..."}` | `{fact}`, 404, or 400 `private_fact` when the words are not allowed |
| `DELETE /v1/parent/facts/<id>` | `{ok:true}` or 404 |
| `DELETE /v1/parent/facts` | Forget everything: `{ok:true,forgotten}` |

Parents use it as the **What Friend knows** page in BunnyTalk.

## Environment

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | `8789` | Listens on 127.0.0.1 only |
| `BUNNYVOICE_PROVIDER` | `mock` | `mock` or `openai` |
| `BUNNYVOICE_TOKEN_FILE` | required | File with bearer token(s), one per line. Compared in constant time |
| `BUNNYVOICE_PARENT_TOKEN_FILE` | required | Parent token file. Must differ from the child token |
| `BUNNYVOICE_DATA_KEY_FILE` | required | 64 hex chars, `head -c 32 /dev/urandom \| xxd -p -c 64` |
| `BUNNYVOICE_DATA_DIR` | `/var/lib/bunnyvoice` | Encrypted database location |
| `BUNNYVOICE_OPENAI_KEY_FILE` | required for openai | File with the API key. Never read from env text, never logged |
| `BUNNYVOICE_TTS_MODEL` | `gpt-4o-mini-tts` | Text-to-speech model for `POST /v1/speak`; the project must allow it. The old placeholder is refused |
| `BUNNYVOICE_TTS_RATE_PER_MIN` / `_DAILY_CHARS` / `_CACHE_MB` | 30 / 30000 / 32 | Speak limits and audio cache. A bedtime story is about 3000 characters |
| `BUNNYVOICE_MODEL` | `gpt-5.4-mini` | Chat model for openai. The old placeholder is refused |
| `BUNNYVOICE_MODERATION_MODEL` | `omni-moderation-latest` | Moderation model |
| `BUNNYVOICE_RATE_PER_MIN` | `20` | Per token |
| `BUNNYVOICE_DAILY_CAP` | `300` | Requests per UTC day, in-memory counter, resets on restart |
| `BUNNYVOICE_MAX_OUTPUT_TOKENS` | `100` | Provider output cap. Stories use a fixed 1400 |
| `BUNNYVOICE_TEMPERATURE` | `0.7` | |

Provider calls: 8 s timeout (20 s for a story), one retry on timeout, network error, 429 or 5xx.

## Tests

```sh
cd companion/bunnyvoice && npm test
```

No network, no key, no install. A fake OpenAI HTTP server covers auth, rate limit, daily cap, input and reply caps, redaction in logs and errors, moderation block (input and reply), encryption at rest, parent auth (child token rejected), delete, retention purge, store failure, retry, timeout, fallback, and the exact request shape sent upstream.

Local smoke with the mock provider:

```sh
umask 077; echo smoke-token > /tmp/bv-token; echo parent-smoke > /tmp/bv-parent; head -c 32 /dev/urandom | xxd -p -c 64 > /tmp/bv-key
BUNNYVOICE_TOKEN_FILE=/tmp/bv-token BUNNYVOICE_PARENT_TOKEN_FILE=/tmp/bv-parent BUNNYVOICE_DATA_KEY_FILE=/tmp/bv-key BUNNYVOICE_DATA_DIR=/tmp/bv-data node main.mjs &
curl -s -X POST 127.0.0.1:8789/v1/talk -H 'authorization: Bearer smoke-token' -d '{"text":"hello","friend":"sprout"}'
```

## Deploy runbook (owner)

1. `useradd --system --no-create-home --shell /usr/sbin/nologin bunnyvoice`
2. Copy `main.mjs gateway.mjs providers.mjs characters.mjs soul.mjs SOUL.md memory.mjs contact.mjs speech.mjs store.mjs package.json` to `/opt/bunnyvoice/` (root-owned, world-readable).
3. `install -d -m 0750 -o root -g bunnyvoice /etc/bunnyvoice`
4. Copy the OpenAI key root-only:
   `install -m 0640 -o root -g bunnyvoice /path/to/openai-key /etc/bunnyvoice/openai-key`
5. Make the child token, parent token and data key: `head -c 32 /dev/urandom | base64 | tr -d '\n' | install -m 0640 -o root -g bunnyvoice /dev/stdin /etc/bunnyvoice/token`
   Parent token and key: same pattern into `/etc/bunnyvoice/parent-token` and `/etc/bunnyvoice/data-key` (`head -c 32 /dev/urandom | xxd -p -c 64`). Copy the parent token root-only to `/etc/bunnytalk/bunnyvoice-parent-token` (`root:bunnytalk 0640`) and set the two BunnyTalk env lines from its `production.env.example`.
6. `install -m 0640 -o root -g bunnyvoice deploy/production.env.example /etc/bunnyvoice/production.env`, then change the model names only if the project needs others.
7. `install -m 0644 deploy/bunnyvoice.service /etc/systemd/system/`, `systemctl daemon-reload`, `systemctl enable --now bunnyvoice`.
8. Caddy: add `deploy/Caddyfile.example` (put your own hostname in it, same pattern as BunnyTalk), reload Caddy. Keep body logging off.
9. Adult smoke test with curl before any watch build points at it.

Rollback: `systemctl disable --now bunnyvoice`. The watch falls back to local speech.
