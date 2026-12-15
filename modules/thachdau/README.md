# RankQuest Thách Đấu (`rankquest-thachdau`)

PvP 1v1 cược Point: hai người chơi thoả thuận mức cược, hệ thống trừ tiền cả hai bên,
người thắng nhận thưởng sau khi trừ phí hệ thống.

## Lệnh

| Lệnh | Ai dùng | Việc |
|---|---|---|
| `/thachdau <người chơi> <point>` | người chơi | Gửi lời mời thách đấu (có gợi ý tên) |
| `/thachdau chapnhan` | người chơi | Nhận lời mời đang chờ (không cần gõ tên) |
| `/thachdau tuchoi` | người chơi | Từ chối lời mời đang chờ |
| `/thachdau huy` | người chơi | Rút lời mời mình đã gửi |
| `/thachdau info` | người chơi | Xem trận/lời mời hiện tại |
| `/rq thachdau bat` / `tat` | admin | Bật/tắt nhận lời mời mới (trận đang chạy vẫn tiếp tục) |
| `/rq thachdau huy <người chơi>` | admin | Huỷ trận đang mở (ACTIVE → DRAW hoàn tiền; STAKING → xếp hàng) |
| `/rq thachdau trangthai` | admin | Xem trạng thái module |
| `/rq thachdau reload` | admin | Nạp lại config |

Mọi lệnh người chơi đều kiểm tra module đang bật và đã khởi động xong.
Mỗi người chỉ có tối đa **một** lời mời chờ nhận và **một** lời mời chờ gửi.
Lời mời nằm **trong RAM**: server restart thì lời mời mất im lặng (chưa trừ tiền).

## Luật chơi

- A thách B với `amount` Point; sau khi B chấp nhận, mỗi người bị trừ `amount`.
- Lời mời hết hạn sau `request.timeoutSeconds`; hết hạn/từ chối/rút lời mời **không tốn gì**.
- Chỉ người ở chế độ Sinh tồn/Phiêu lưu mới tham gia; PvP của **cả hai** level phải bật
  (kiểm tra lúc gửi và lúc chấp nhận, không kiểm lại giữa trận).
- Nút `[Chấp nhận]` chỉ bấm được khi B đủ Point tại lúc gửi tin (nếu thiếu: nút xám,
  không có ClickEvent, hover báo số Point cần/có). Dù bấm nút hay gõ tay, server **luôn**
  kiểm tra lại toàn bộ điều kiện.
- Trận kéo dài `duel.durationMinutes`, có thanh đếm ngược riêng cho hai người (mm:ss).
- Admin `tat` chỉ chặn lời mời mới; trận đang chạy vẫn kết thúc bình thường.

### Trường hợp THUA (người kia THẮNG)

| Trường hợp | Lý do ghi trong DB | Tin nhắn người thua |
|---|---|---|
| Bị chính đối thủ giết | `KILLED_BY_OPPONENT` | "… đã bị tiêu diệt bởi …" |
| Chết vì mob/ngã/**bị người thứ ba giết** | `DEATH` | "Bạn đã khiêu chiến thất bại · Lý do: tử vong" |
| Thoát game / mất kết nối (server đang chạy) | `QUIT` | "… Lý do: thoát game" |
| Nổ totem (`duel.loseOnTotemPop = true`) | `TOTEM` | "… Lý do: nổ totem" |

Bị người thứ ba giết **vẫn tính thua** — chỉ khác nhãn lý do và mẫu tin nhắn.
Nổ totem cũng **tính thua** khi bật cờ (mặc định bật).

### Trường hợp HOÀ (hoàn đủ cược, không thu phí)

Hết giờ (`TIMEOUT`), hai người cùng thoả điều kiện thua trong **một tick** (`BOTH_DOWN`),
một người đổi sang creative/spectator giữa trận (`GAMEMODE`), admin huỷ (`ADMIN`),
server khởi động lại khi trận đang ACTIVE (`RESTART`).

## Công thức tiền

```
pool  = 2 * amount                     (long, kiểm tra không vượt Integer.MAX_VALUE)
fee   = (pool * feePercent + 50) / 100 (làm tròn tới đơn vị gần nhất)
prize = pool - fee
```

- `fee` bị huỷ khỏi lưu thông (không cộng cho ai), ghi audit `thachdau_fee`.
- Thắng: người thắng nhận `prize`; người thua mất `amount`.
- Hoà/huỷ/khởi động lại: **không thu phí**, mỗi người được hoàn đúng `amount`.
- Mọi bước tiền dùng khoá idempotency `thachdau:stake|refund|prize:<id>:<NameKey>`
  (tên đã chuẩn hoá chữ thường); trước khi ghi luôn tra bảng `transactions`
  (FOUND/NOT_FOUND/ERROR) nên **không bao giờ trả/trừ hai lần**.

## Bảng chuyển trạng thái trận

| Từ | Sang | Hợp lệ | Ghi chú |
|---|---|---|---|
| `STAKING` | `ACTIVE` | ✔ | Chỉ khi đã trừ đủ cược của **cả hai** bên |
| `STAKING` | `CANCELLED` | ✔ | Huỷ trước khi bắt đầu; hoàn phần đã trừ |
| `STAKING` | `FINISHED` / `DRAW` | ✘ | `UPDATE` trả 0 dòng |
| `ACTIVE` | `FINISHED` | ✔ | Chốt winner/loser/fee/prize |
| `ACTIVE` | `DRAW` | ✔ | Hết giờ, cùng thua, đổi gamemode, admin huỷ, crash |
| `ACTIVE` | `CANCELLED` / `ACTIVE` | ✘ | Không huỷ trực tiếp, không kích hoạt lại |
| `FINISHED` | bất kỳ | ✘ | Trạng thái cuối; chỉ đánh dấu `prize_paid` một lần |
| `DRAW` | bất kỳ | ✘ | Trạng thái cuối |
| `CANCELLED` | bất kỳ | ✘ | Trạng thái cuối |

Kết thúc luôn dùng `UPDATE ... WHERE id=? AND state='ACTIVE'` và chỉ tiếp tục khi số dòng = 1,
nên dù nhiều sự kiện đến cùng lúc, mỗi trận chỉ có **một** kết quả.

## Hành vi khi restart / shutdown

| Thời điểm | Hành vi |
|---|---|
| Server tắt (`SERVER_STOPPING`) | Ngắt kết nối do server tắt **không tính thua**; bossbar dọn ngay; trạng thái RAM xoá |
| Khởi động lại, trận đang `STAKING` | Coi như chưa bắt đầu → `CANCELLED`, hoàn phần đã trừ (nếu có) |
| Khởi động lại, trận đang `ACTIVE` | Coi là **HOÀ** → `DRAW`, hoàn đủ cược cho cả hai (`RESTART`) |
| Khởi động lại, `FINISHED` chưa trả thưởng | Trả nốt `prize` cho người thắng đúng một lần |
| Khởi động lại, `DRAW`/`CANCELLED` còn refund dở | Hoàn nốt phần còn thiếu |
| Migration lỗi / khôi phục lỗi | Module **ĐÓNG** (không nhận lời mời), log + audit + báo admin online |
| Thanh toán lỗi giữa trận | Giữ nguyên trạng thái đã chốt, log + audit + báo admin, **thử lại mỗi tick** |

Khôi phục **không bao giờ trừ thêm Point**: chỉ hoàn tiền đã trừ hoặc trả thưởng còn thiếu.

## Cấu hình

`config/rankquest/thachdau/config.json` (tự tạo, nạp lại bằng `/rq thachdau reload`):

- `enabled`, `request.timeoutSeconds` (60), `request.cooldownSeconds` (30)
- `duel.durationMinutes` (60), `duel.feePercent` (5), `duel.minAmount` (100),
  `duel.maxAmount` (1 000 000), `duel.loseOnTotemPop` (true), `duel.broadcastResult` (false)
- `sounds.{request,accepted,rejected,win,lose,draw,broadcast}`: mỗi mục `{id, volume, pitch}`,
  `null` = tắt. Id không có trong registry sẽ **tự tắt riêng âm đó** (có cảnh báo log),
  các âm còn lại vẫn chạy. Âm thanh phát riêng cho từng người (trừ `broadcast` khi bật
  `broadcastResult`). Mặc định: `block.note_block.pling`, `ui.toast.challenge_complete`,
  `entity.villager.no`, `entity.player.levelup`, `entity.wither.death` (volume 0.5),
  `block.note_block.bell`, broadcast `null`.
- `messages.*`: toàn bộ câu chữ, hỗ trợ placeholder `{challenger} {challenged} {opponent}
  {amount} {balance} {prize} {stake} {winner} {loser} {reason} {seconds} {time} {min} {max}
  {fee} {duration} {state}`. Placeholder lạ chỉ gây cảnh báo log.

Giá trị `0` ở `minAmount`, `maxAmount`, `durationMinutes`, `request.timeoutSeconds` được coi là
"chưa đặt" → về mặc định; `feePercent = 0` và `cooldownSeconds = 0` là hợp lệ (giữ nguyên 0).
Khi config phải tự sửa: log từng trường (`cũ -> mới`), tạo `config.bak-<timestamp>.json` đúng
một lần trước khi ghi đè, giữ nguyên khoá lạ, **không ghi lại file nếu không có thay đổi**.
File hỏng: đổi tên `config.broken-<timestamp>.json` rồi dùng mặc định.

## Kiểm thử

```bash
./gradlew :rankquest-thachdau:test --offline
THACHDAU_SIM_DUELS=100000 ./gradlew :rankquest-thachdau:test --offline --tests '*DuelSimulationTest'
```

Bao gồm: config/normalize/backup, âm thanh, tin nhắn, công thức tiền (làm tròn, hoà không phí),
khoá idempotency chứa NameKey, migration + schema chưa sẵn sàng, toàn bộ ma trận chuyển trạng
thái (kể cả các chuyển bị cấm), khôi phục sau crash ở mọi trạng thái, thử lại tiền mỗi tick,
engine (lời mời/cooldown/hết hạn/từ chối/rút/thiếu tiền/PvP/gamemode/offline, chết do đối thủ,
mob, người thứ ba, thoát game, totem bật–tắt, hai người cùng thua một tick, hết giờ, đổi
gamemode, shutdown không tính thua), mô phỏng ngẫu nhiên có crash/restart.

### Chưa kiểm được bằng test tự động (phải test tay trên server thử, 2 tài khoản)

1. **Mixin totem thật sự áp dụng**: bật `loseOnTotemPop`, A cầm Totem of Undying, để B đánh chết.
   *Mong đợi*: A bị tính **thua** với lý do "nổ totem"; B nhận thưởng; log khởi động không có
   cảnh báo mixin. (Nếu bản Minecraft đổi tên phương thức, server vẫn khởi động, log có cảnh báo,
   tính năng totem coi như tắt.)
2. **ClickEvent/HoverEvent**: A gửi lời mời khi B **đủ** Point → B thấy `[Chấp nhận]` xanh, hover
   "Bấm để chấp nhận · cần N point", bấm 1 lần là chạy, không có hộp thoại xác nhận; `[Từ chối]`
   đỏ luôn bấm được. Lặp lại khi B **thiếu** Point → `[Chấp nhận]` xám, không bấm được, hover
   "Không đủ point (cần N, hiện có M)".
3. **Âm thanh**: mỗi sự kiện (mời/nhận/từ chối/thắng/thua/hoà) chỉ phát cho đúng người;
   sửa một id thành id sai trong config + reload → chỉ âm đó tắt, các âm khác vẫn kêu;
   `lose` (wither death) nghe nhỏ hơn rõ rệt (volume 0.5).
4. **Bossbar**: cả hai thấy "Thách đấu với <đối thủ> · còn mm:ss" giảm đều mỗi giây (không nhảy,
   không tăng lại), biến mất khi trận kết thúc; người thoát giữa trận không còn bossbar khi vào lại;
   `/rq thachdau tat`/`bat` không làm bossbar của trận đang chạy biến mất.
5. **Crash thật `kill -9`** giữa trận ACTIVE và **`/stop`**: cả hai trường hợp đều không tính thua;
   sau khi khởi động lại, trận thành HOÀ, mỗi người được hoàn đúng `amount` một lần
   (đối chiếu `transactions` + số dư). `/rq thachdau tat` khi đang có trận: trận vẫn kết thúc,
   nhưng không ai gửi được lời mời mới.

## Ghi chú phát hành

- Module phát hành cùng version repo (xem `version.txt`), phụ thuộc `rankquest-core >= 1.1.0`
  (API 2 — bản 1.1.0 đã có `registerModuleMigrations`, `audit`, `addDirect`, `balanceSyncOnDbThread`).
  Chạy được với core 1.1.0 trở lên; khuyến nghị dùng core cùng bản 1.5.0 cho đồng bộ.
- Admin huỷ trận ACTIVE dùng chung đường DRAW: hoàn đủ cược, có audit.
