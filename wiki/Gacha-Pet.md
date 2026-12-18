# Gacha Pet

Mở khóa thú cưng (pet) bằng **Pet Key** thông qua rương gacha kiểu CS:GO. Pet đi theo bạn bất tử, không va chạm, và khi trang bị sẽ tặng buff stat **kèm giảm thuế**.

## Tổng quan 60 pet

| Bậc | Số lượng | PetRarity Core | Màu GUI |
| --- | --- | --- | --- |
| Thường (COMMON) | 20 | `COMMON` | §7 xám |
| Trung Bình (UNCOMMON) | 20 | `UNCOMMON` | §a xanh lá |
| Thượng Cổ (RARE) | 20 | `RARE` | §d hồng tím |

Mỗi pet dùng **mob vanilla** (wolf, fox, warden, ender dragon...) và có thể tùy biến mặc giáp / cầm kiếm / đội mũ trong config.

## Vòng lặp gameplay

```
/gacha (chọn 1 trong 3 rương)
   ↓ trừ Point (qua EconomyCoreApi, có thuế/routing)
   ↓ nòng quay CS:GO ở hàng giữa GUI 6×9
   ↓ dừng → 1 trong 3 nhóm thưởng:
     ├─ Quặng (vật phẩm thường)
     ├─ Thẻ Point (cộng thẳng Point, TRỪ thuế TNCN)
     └─ Key Pet (soulbound, không bán/ giao dịch được)
         ↓ chuột phải Key → GUI quay pet
         ├─ Key bậc nào chỉ mở pet CÙNG bậc
         ├─ Pet đã sở hữu tự LOẠI khỏi pool (chống trùng tuyệt đối)
         ├─ Full 20/20 → ô thành kính xanh "Chúc mừng..."
         └─ Kết quả: Rỗng | Item linh tinh | Pet mới → /pet
```

## Giá rương & tỷ lệ (mặc định, chỉnh trong `config/rankquest/gachapet/config.json`)

| Rương | Giá Point | Key Pet | Thẻ Point | Quặng | Rỗng |
| --- | --- | --- | --- | --- | --- |
| 1 – Thường | 500 | 40 | 30 | 20 | 10 |
| 2 – Trung Bình | 1 500 | 40 | 30 | 20 | 10 |
| 3 – Thượng Cổ | 5 000 | 40 | 30 | 20 | 10 |

**Thẻ Point bị trừ thuế TNCN** (`point_card_tax_percent`, mặc định 10%).

## `/pet` — quản lý pet

- `/pet` mở GUI danh sách pet đang sở hữu.
- **Chuột phải** vào pet: trang bị / đổi / tháo.
- Tối đa **1 pet active** cùng lúc — đeo con khác thì tự đổi.
- Pet active có ⭐ vàng.

## Pet entity — hành vi

| Hành vi | Chi tiết |
| --- | --- |
| **Bất tử** | Không nhận sát thương, quái không giết được, HP luôn đầy |
| **Không va chạm** | `noPhysics` — không cản đường đào block / di chuyển |
| **Đi theo chủ** | Goal `FollowOwner` |
| **Teleport về** | Chủ đi quá 48 blocks → pet teleport về, cooldown 3s |

## Buff stat & giảm thuế

Pet active ghi attribute vào `Pet.attributes` của Core, module đọc và áp dụng:

### Giảm thuế (qua `TaxModifierProvider`)

| Attribute | Category | Ví dụ pet |
| --- | --- | --- |
| `tax_income_reduce_percent` | `income_tax` | Wolf COMMON -5%, Warden RARE -15% |
| `tax_shop_buy_reduce_percent` | `shop_buy_tax` | Wandering Trader -5%, Beefsteak Boss -8% |
| `tax_shop_sell_reduce_percent` | `shop_sell_tax` | Trader Llama -5%, Beefsteak Boss -8% |
| `tax_general_reduce_percent` | fallback buy+sell | Breeze -3%, Wither -7%, Crystal Golem -7% |

**Giới hạn từ Core:**
- Trần giảm **50%** tổng thuế (`maximum_reduction = 0.50`)
- Phải **active pet** (`require_active_pet = true`)
- Chỉ áp cho category trong `pet_tax.allow_categories`

### Buff combat / tiện ích

| Attribute | Hiệu ứng | Ví dụ |
| --- | --- | --- |
| `attack_power_percent` | + damage attribute modifier | Warden +20, Wither +30 |
| `movement_speed_percent` | + speed modifier | Dolphin +10, Endermite +12 |
| `damage_reduction_percent` | + armor modifier | Iron Golem +10, Warden +20 |
| `health_regen_per_sec` | MobEffect Regeneration | Pufferfish 2.0/s |
| `mining_efficiency_percent` | Đào nhanh hơn | Elder Guardian +15 |
| `fishing_luck_percent` | May mắn câu cá | Salmon +30 |
| `xp_gain_percent` | + XP | Allay +10 |
| `fortune_level` | + Fortune đào quặng | Sniffer 1, Elder Guardian 2 |

Buff **tự đồng bộ lại** khi relog, respawn hoặc đổi dimension (Nether ↔ Overworld ↔ End).

## Lệnh

| Lệnh | Ai | Việc |
| --- | --- | --- |
| `/gacha` | người chơi | Mở GUI chọn rương 1/2/3 |
| `/gacha buy <1\|2\|3>` | người chơi | Mua rương và quay |
| `/pet` | người chơi | GUI danh sách pet, chuột phải để equip/unequip |
| `/rq gachapet givekey <player> <rarity>` | admin | Đưa Pet Key (COMMON/UNCOMMON/RARE) |
| `/rq gachapet reload` | admin | Nạp lại config |
| `/rq gachapet resetpool` | admin | Reset sở hữu (chỉ test!) |

## Chống gian lận

- **Pet Key & Thẻ Point** định danh bằng **custom item component** (`gp:item_type`, `gp:owner_uuid`, `gp:points`) → đổi tên item không lừa hệ thống được.
- Key **soulbound** theo người chơi, không bán / giao dịch được.
- Pet đã sở hữu bị loại khỏi pool quay → không thể trúng trùng.
- Số dư, sở hữu pet lưu **SQLite theo UUID** → đổi máy vẫn còn.

## Hỏi đáp

**Pet Key nhận rồi mở thế nào?** Chuột phải vào Key trong túi đồ.

**Được đeo 2 pet không?** Không — tối đa 1, equip con mới tự tháo con cũ.

**Thuế giảm thật không?** Có, xem `/thue` — cột "Pet giảm" hiện từng lần giảm.
