# RankQuest Tài Xỉu

The module stores game configuration in `config/rankquest/taixiu/config.json` and webhook configuration in `config/rankquest/taixiu/webhook.json`. The webhook is disabled by default. Never commit `webhook.json`; its URL and signing secret are credentials.

Webhook delivery is outgoing only and at-least-once. A receiver should deduplicate retries using the stable `eventId`. Delivery order is not guaranteed when retries occur.
When enabled, the default events include `opened`, `settled`, and `voided`: the open event
is queued as the session starts (with its commitment hash), and the result event is queued
after settlement with the dice and revealed seed. Existing configs using the previous
default event list are upgraded to include `opened`.

## Commands

Players use `/taixiu tai <amount>`, `/taixiu xiu <amount>`, `/taixiu info`,
`/taixiu lichsu [count]`, `/taixiu verify <session>`, and `/taixiu luatchoi`.
Admin commands are under `/rq taixiu`: `reload`, `state on|off`, `settime <seconds>`,
`setresult <die1> <die2> <die3>` (applies to the current session), `void`, `bank`,
and `webhook status|test|retry`. Admin access is checked through RankQuest permissions.
`settime` affects only the next session; edit `config.json` for a persistent duration.
The settlement broadcast reveals the seed after payout settlement. Players can also use
`/taixiu verify <session>` to check the commitment and see the revealed seed.

The default session length remains 60 seconds. A new session opens 15 seconds after the
previous session is settled; set `session.nextSessionDelaySeconds` in `config.json` to
change that interval (0 opens the next session immediately). The scheduled open time is
stored in the module database, so the delay survives a server restart. The bossbar shows
the current Tài and Xỉu Point totals and the remaining session time. Sounds play when a
session opens, betting locks, a result is announced, a session is voided, and a player's
bet is accepted.

Webhook settings are never accepted as command arguments. Edit `webhook.json`, then run
`/rq taixiu reload`. Status output masks the URL to its host. The sender rejects private,
loopback, link-local, and reserved addresses unless `allowPrivateNetwork` is explicitly
enabled, re-resolves immediately before sending, and never follows redirects. HTTP is
permitted only for an explicitly allowed private/loopback literal. Discord messages disable
mentions; player names are omitted unless `includeWinners` is enabled, in which case at most
five winners are included.

The outbox polls every two seconds and sends at most one request per second on its own
daemon thread. 2xx responses are marked SENT; 429 honors `Retry-After` up to five minutes;
401/403/404 and redirects become DEAD; transient failures use exponential retries, capped
at one hour, with a 60-second circuit break after five consecutive failures. SENT rows are
pruned according to `retentionDays`; excess PENDING rows are marked DEAD according to
`maxPending`. A crash after remote acceptance but before the SENT update can deliver the
same event again, so receivers must deduplicate by `eventId`. Sort by `session.id`, since
retries mean event order is not guaranteed.

For `format: "json"`, a non-empty `secret` signs the exact UTF-8 request body with
HMAC-SHA256 using `UTF8(secret)` as the key. The sender includes
`X-TaiXiu-Signature: sha256=<lowercase hex>`, `X-TaiXiu-Event-Id`, and
`X-TaiXiu-Schema: 1`. The event ID is persisted in the outbox and reused on retries.

## Persistence

The module registers additive migrations through the core `module_schema` registry; it does not change SQLite `user_version`. Its JDBC repository stores sessions, bets, the house-bank ledger, persistent settings, and webhook outbox rows. Repository SQL runs on the core DB thread. Bank-ledger and outbox writes require `DatabaseManager.inTransaction` so their related rows commit or roll back together. Recovery of a `PENDING` bet reads only the core `transactions` table and returns `FOUND`, `NOT_FOUND`, or `ERROR` distinctly.
Session history and auto-incrementing session numbers live in the same persistent
`config/rankquest/rankquest.db` file and are retained across server restarts; deleting or
replacing that database will also remove the history.

## Verify a settled result

The fairness stream uses HMAC-SHA256 with `UTF8(seedHex)` as its key; do not hex-decode the seed first. The seed commitment is lowercase hex of `SHA-256(UTF8(seedHex))`. For session `id`, block 0 uses the UTF-8 message `taixiu:<id>` and block `n >= 1` uses `taixiu:<id>:<n>`. Concatenate blocks in order and continue consuming bytes across block boundaries. Reject bytes greater than or equal to 252; each remaining byte maps to a die with `(byte % 6) + 1`. If `disableSpecial` is enabled, discard all three dice and continue from the same byte stream whenever the total is 3 or 18.

Independent test vector:

```text
seedHex   = 000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f
seed_hash = 6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b
session 1 block 0  = e6494974d6ccc96709b81ff51fb583d0b55a4481c701a36e57314edc995e4ea4
session 1 block 1  = 96090e52a035eba5d01174912bedc850f6e60892b042de41693ab534c3bd7ab7
session 1 block 2  = dbc0728d2b94161e9e225381fa87fdbf64b9d3524db0ea867fb5a1323afc367e
session 1 block 10 = ae82c1af951d5dbcdd1705c24b85ee2a588066e774a20d8fa83086295efad258

disableSpecial=false:
  session 1      -> (3, 2, 2), total 7
  session 2      -> (6, 4, 4), total 14
  session 3      -> (2, 4, 1), total 7
  session 42     -> (4, 3, 2), total 9
  session 1000000 -> (3, 3, 5), total 11

session 230:
  disableSpecial=false -> (1, 1, 1), total 3
  disableSpecial=true  -> (2, 1, 4), using the first six accepted bytes
```

Verification proves that a result was not changed after its commitment was published. It does not prove that an operator with database access could not see the seed before publishing the result.
