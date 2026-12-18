# Thuế

Hệ thống thuế tập trung của Core (`TaxService`). Mọi giao dịch đi qua một **transaction SQLite duy nhất** — không thể double-spend, không tính thuế 2 lần.

## Nguồn thu thuế đang bật

| # | Category | Nguồn | Ai chịu | Tỷ lệ mặc định |
| --- | --- | --- | --- | --- |
| 1 | `shop_buy_tax` | `/itemshop` mua hàng | Người mua (payer) | **0,5%** |
| 2 | `shop_sell_tax` | `/sell`, `/sellgui`, `/sellall` | Người bán (receiver) | **0,5%** |
| 3 | `tx_tax` | Tài Xỉu thắng cược | Người nhận | **0,5%** trên lợi nhuận ròng |
| 4 | `lottery_tax` | Vé số / thách đấu trúng thưởng | Người nhận | **0,5%** |
| 5 | `transfer_tax` | `/pay` chuyển Point | Người gửi (payer) | **0,5%** từ 500.000 |
| 6 | `income_tax` | Định kỳ 3 ngày/lần trên số dư | Theo tài sản | Lũy tiến 0/5/12/18% |
| 7 | `auction_fee` | Đấu giá | Người bán | 5% (**phí dịch vụ**, Pet không giảm) |

Đang tắt (admin bật được): `bank_transfer_tax`, `player_trade_tax`, `wealth_tax`, `reward_tax`.

## Biểu thuế TNCN lũy tiến (mặc định)

| Số dư | Thuế suất |
| --- | --- |
| ≤ 500.000 | 0% |
| 500.001 – 1.000.000 | 5% |
| 1.000.001 – 2.500.000 | 12% |
| > 2.500.000 | 18% |

Thu khi người chơi vào server, chu kỳ 3 ngày, chỉ áp số dư ≥ 500.000.

## Tiền thuế đi đâu (routing 70/30)

```
Thuế thực thu (sau khi Pet giảm)
   ├─ 70% → Quỹ Server (core_bank://system:treasury) — admin chi tiêu
   └─ 30% → BURN 🔥 — bị hủy khỏi nền kinh tế, chống lạm phát
```

## Pet giảm thuế

Pet active cung cấp `TaxModifier` qua `TaxModifierProvider` (`gachapet`):

- Trần giảm tối đa **50%** tổng thuế
- Phải **active pet** mới giảm
- Xem chi tiết: [Gacha Pet](Gacha-Pet)

## Lệnh admin

| Lệnh | Việc |
| --- | --- |
| `/thue` | GUI thuế TNCN, mỗi ô một lần thu |
| `/tax info\|tuan\|thang\|lichsu` | Thuế đã nộp theo loại |
| `/core tax info\|reload\|enable\|disable` | Xem / nạp / bật tắt |
| `/core tax set <category> <rate>` | Đặt thuế suất |
| `/core tax routing <quỹ%> <burn%>` | Phân bổ thuế thực thu |
| `/core tax modifier on\|off\|limit <%>` | Bật tắt / trần giảm thuế Pet |
| `/core tax income interval <ngày>` | Chu kỳ TNCN |
| `/core tax income collect <người chơi>` | Ép thu ngay |

## Config

`config/rankquest/tax.json` — thay đổi lúc chạy lưu vào bảng `core_tax_overrides` (restart không mất); `/core tax reset` quay về file.
