# RankQuest Tài Xỉu

The module stores game configuration in `config/rankquest/taixiu/config.json` and webhook configuration in `config/rankquest/taixiu/webhook.json`. The webhook is disabled by default. Never commit `webhook.json`; its URL and signing secret are credentials.

Webhook delivery is outgoing only and at-least-once. A receiver should deduplicate retries using the stable `eventId`. Delivery order is not guaranteed when retries occur.
When enabled, the default events include `opened`, `settled`, and `voided`: the open event
is queued as the session starts, and the result event is queued after settlement with the
dice. The optional event `predetermined` (off by default, see below) sends the result as
soon as the session opens. With `fairness.exposeSeed = false` (the default) no seed field of any kind is put in
the payload; with `exposeSeed = true` the previous payloads are restored (`seedHash` on
open, `seedRevealed` after settlement). Payloads already queued in the outbox keep the
form they had when they were written, so flipping the flag later does not rewrite history.
Existing configs using the previous default event list are upgraded to include `opened`.

## Commands

Players use `/taixiu tai <amount>`, `/taixiu xiu <amount>`, `/taixiu info`,
`/taixiu lichsu [count]`, and `/taixiu luatchoi`. `/taixiu verify <session>` only exists
while `fairness.exposeSeed = true`; with the default `false` it answers that the command is
not available.
Admin commands are under `/rq taixiu`: `reload`, `state on|off`, `settime <seconds>`,
`setresult <die1> <die2> <die3>` (applies to the current session), `void`, `bank`,
`verify <session>`, and `webhook status|test|retry`. Admin access is checked through
RankQuest permissions and every admin command is audited, including denied attempts.
`settime` affects only the next session; edit `config.json` for a persistent duration.
`/rq taixiu verify` recomputes the dice from the seed stored in the database and prints only
the conclusion (`KHỚP` / `KHÔNG KHỚP` / `ADMIN CAN THIỆP`) plus the dice; it never prints
the seed or the hash, in chat or in the log. Unsettled sessions are refused.

The default session length remains 60 seconds. A new session opens 15 seconds after the
previous session is settled; set `session.nextSessionDelaySeconds` in `config.json` to
change that interval (0 opens the next session immediately). The scheduled open time is
stored in the module database, so the delay survives a server restart. The bossbar shows
the Tài and Xỉu Point totals plus a countdown to the betting lock (`Còn Xs để đặt cược`),
then the lock window (`Đã khoá cược · kết quả sau Ys`) and `Đang trả thưởng` while payouts
run. It is drawn from a single immutable display snapshot on the server thread, so the
countdown is monotonic within a phase and is not affected by wall-clock jumps. Sounds play
when a session opens, betting locks, a result is announced, a session is voided, and a
player's bet is accepted.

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

The `settled` (and `voided`) payloads include a per-player list of the session when
`includeBetDetails` is enabled (default `true`): `session.betCount`, `session.betsShown`
and `session.bets`, an array of `{name, side, stake, result, payout, profit}` sorted by the
absolute profit, capped at 50 rows so the payload stays under 16 KiB. `result` is `WIN`,
`LOSE` or `REFUND`; `profit` is `payout - stake` for a win, `-stake` for a loss and `0` for
a refund (tax is already inside `payout`). For `format: "discord"` the same data is sent as
an `Đặt cược` field (`Mia: XỈU 100 → +90`), at most 10 lines plus a "+N người khác" tail.
Set `"includeBetDetails": false` to keep only the totals and the top winners.

For `format: "json"`, a non-empty `secret` signs the exact UTF-8 request body with
HMAC-SHA256 using `UTF8(secret)` as the key. The sender includes
`X-TaiXiu-Signature: sha256=<lowercase hex>`, `X-TaiXiu-Event-Id`, and
`X-TaiXiu-Schema: 1`. The event ID is persisted in the outbox and reused on retries.

## Persistence

The module registers additive migrations through the core `module_schema` registry; it does not change SQLite `user_version`. Its JDBC repository stores sessions, bets, the house-bank ledger, persistent settings, and webhook outbox rows. Repository SQL runs on the core DB thread. Bank-ledger and outbox writes require `DatabaseManager.inTransaction` so their related rows commit or roll back together. Recovery of a `PENDING` bet reads only the core `transactions` table and returns `FOUND`, `NOT_FOUND`, or `ERROR` distinctly.
Session history and auto-incrementing session numbers live in the same persistent
`config/rankquest/rankquest.db` file and are retained across server restarts; deleting or
replacing that database will also remove the history.

## Fairness and seed exposure

`config/rankquest/taixiu/config.json` accepts an optional block:

```json
"fairness": { "exposeSeed": false }
```

`exposeSeed = false` is the default and also applies when the block is missing, so old
configs keep working. In this mode the seed hash and the seed never reach a player: no
open announcement hash, no lock or result message, no bossbar text, no `/taixiu info`,
`/taixiu lichsu` or `/taixiu luatchoi` output, no `/taixiu verify` command, no webhook
field, and no log/audit/exception/`toString()` output (`SessionRecord` and `SessionDraft`
mask seed fields as `***`). The seed is still generated and stored in the database, the
dice are still derived from it, and an administrator can re-check any settled session.
The honest statement shown to players is: **"Kết quả mỗi phiên được tạo bằng seed ngẫu
nhiên lưu trên máy chủ và quản trị viên có thể kiểm tra lại; người chơi không tự kiểm
chứng được."**

Consequences of the default mode:

- A player cannot prove that a result was not tampered with; there is no public commitment
  to check against.
- Anyone with database access, and any use of `/rq taixiu setresult`, can influence a
  result. `setresult` is recorded with the `admin_override` flag and audited, but a
  database-level edit is only visible to whoever can read the database.
- The seed lives in `rankquest.db`, so the database file and every backup of it must stay
  access-controlled.
- Turning `exposeSeed = true` later cannot retroactively prove that sessions played while
  the seed was hidden were untouched. Treat those sessions as unaudited.

`exposeSeed = true` restores the old behaviour: the commitment hash is announced when a
session opens, the seed is printed by `/taixiu verify` after settlement, and webhook
payloads carry `seedHash` / `seedRevealed`.

## Result fixed at session open (`predetermined` event)

The dice of a session are derived from the seed that is created with the session, so the
result is already fixed the moment a session opens. Add `predetermined` to
`webhook.json`'s `events` list to push that result immediately as `session.predetermined`
instead of waiting for settlement:

```json
{ "events": ["opened", "settled", "voided", "predetermined"] }
```

The payload (json) contains `session.id`, `session.state`, `session.dice`, `session.total`,
`session.outcome`, `openedAt`, `closesAt` and `lockAt` — only the result, no bets yet;
with `exposeSeed = true` it also carries `seedHash`, never `seedRevealed`. The details of
who bet on which side and their profit/loss follow with the `settled` event. Keep the
event off unless the receiving endpoint is trusted:

- **The payload reveals the outcome of a session that is still accepting bets.** If the
  event goes to a public channel (a Discord channel, a public HTTP endpoint), players can
  read the result before the betting window closes.
- `/rq taixiu setresult` still overrides the result, and the settled event then differs
  from the predetermined one (`adminOverride = true`).
- A voided session still leaves a predetermined event behind; treat `session.voided` as the
  cancellation signal.
- The determined dice are kept for the running session, so changing
  `rules.disableSpecial` mid-session no longer changes the final result of that session.

With `exposeSeed = false` the predetermined payload never contains a seed or a hash, so it
cannot be used to check the result independently.

## Verify a settled result (internal, developer documentation)

The section below is for developers and administrators; it is not shown in game when the
seed is hidden.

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

Verification proves that a result was not changed after its commitment was published. It does not prove that an operator with database access could not see the seed before publishing the result. With `fairness.exposeSeed = false` there is no published commitment at all, so even that narrower claim does not apply.
