# Changelog

## 1.4.0

- Webhook ket thuc phien gui chi tiet dat cuoc: `session.bets` gom `name`, `side`, `stake`,
  `result` (WIN/LOSE/REFUND), `payout`, `profit` (lai/lo thuc te, da tru thue), kem
  `betCount`/`betsShown`; toi da 50 dong de payload luon duoi 16 KiB. Discord nhan them
  field "Dat cuoc" (`Mia: XIU 100 → +90`, toi da 10 dong).
- Them `includeBetDetails` trong `webhook.json` (mac dinh `true`) de bat/tat danh sach nay.
- Su kien `predetermined` van chi gui ket qua ngay khi mo phien (khong kem danh sach cuoc).

## 1.3.0

- Module tai xiu: thanh dem nguoc duoc ve lai tu mot nguon su that duy nhat
  (`DisplayState` + `DisplayBus` + `CountdownRenderer` + `BossbarRenderer`) tren server
  thread, chi gui goi khi noi dung doi; het canh dong ho nhay lui khi gia han phien trong,
  khi dong ho tuong bi chinh, hay khi tra thuong bi ket. Trang thai OPEN dem toi `lock_at`,
  LOCKED dem toi `closes_at`, RESULTED hien "Dang tra thuong".
- An seed mac dinh: `config/rankquest/taixiu/config.json` co `fairness.exposeSeed` (mac
  dinh `false`, config cu thieu khoi nay van chay). Khi an, seed_hash/seedHex khong con xuat
  hien trong chat, bossbar, `/taixiu info|lichsu|luatchoi`, `/taixiu verify`, webhook,
  log/audit/exception/`toString()`. DB van luu seed de tinh xuc xac va de admin kiem tra.
- `exposeSeed = true` khoi phuc hanh vi cu (cong bo seed_hash khi mo phien, seed sau khi tat
  toan, truong seed trong webhook, cau "provably fair" trong luatchoi/README).
- Them lenh admin `/rq taixiu verify <phien>`: tinh lai xuc xac tu seed trong DB, chi in
  KHOP / KHONG KHOP / ADMIN CAN THIEP kem xuc xac, khong in seed; audit ca lan bi tu choi.
  Lenh `/taixiu verify` cua nguoi choi chi con dung khi `exposeSeed = true`.
- Webhook: them su kien tuy chon `predetermined` (mac dinh TAT). Khi bat, ket qua duoc chot
  ngay luc mo phien va day webhook `session.predetermined` kem xuc xac/tong/ket qua (khong
  co seed khi an seed). Canh bao: payload nay tiet lo ket qua truoc khi dong cuoc, chi bat
  cho endpoint tin cay; `setresult` cua admin van co the ghi de ket qua cuoi cung.
- Ket qua cua phien duoc giu lai tu luc mo phien, nen doi `rules.disableSpecial` giua phien
  khong lam ket qua cuoi cung lech voi ket qua da chot.
- Tai lieu `modules/taixiu/README.md`: muc "Fairness and seed exposure" va mo ta su kien
  webhook moi.

## 1.1.0

- Tuong thich nguoc voi rankquest-core 1.0.0.
- Them API version va co che require API.
- Them transaction scope va migration additive cho module.
- Bo sung giao dich Point an toan, replay idempotency va chan tran.
