# Pet v3 — JSON mẫu & cấu hình

Tất cả file nằm dưới `config/rankquest/`. Pet admin đặt trong `pets/*.json`
(mỗi file 1 pet), đăng ký qua `pets.json` (mặc định `loadAll: true`).

## 1. Pet động vật (Nhóm A — chỉ số thấp, 0 buff mặc định)

`pets/meo_vang.json`
```json
{
  "id": "meo_vang",
  "display": "§6Mèo Vàng",
  "entityType": "minecraft:cat",
  "rarity": "COMMON",
  "group": "animal",
  "enabled": true,
  "allowGacha": true,
  "attributes": { "tax_income_reduce_percent": "0.06" },
  "equipment": { "head": "minecraft:golden_helmet" }
}
```
- `attributes` cố định (giảm thuế...) được GIỮ NGUYÊN và merge với kết quả random.
- Muốn pet A có buff: đặt `groupAnimal.buffCountMin > 0` trong `gachapet.json`.

## 2. Pet quái vật (Nhóm B — chỉ số trung bình, random 1–2 buff)

`pets/zombie_cute.json`
```json
{
  "id": "zombie_cute",
  "display": "§aZombie Cute",
  "entityType": "minecraft:zombie",
  "rarity": "UNCOMMON",
  "group": "monster",
  "enabled": true,
  "allowGacha": true,
  "randomStats": true,
  "randomBuffs": true,
  "icon": "minecraft:zombie_head"
}
```

## 3. Pet Boss (Nhóm C — chỉ số cao, random 3–4 buff mạnh, hiếm)

`pets/warden_pet.json`
```json
{
  "id": "warden_pet",
  "display": "§4§lWarden ★",
  "entityType": "minecraft:warden",
  "rarity": "RARE",
  "group": "boss",
  "enabled": true,
  "allowGacha": true,
  "randomStats": true,
  "randomBuffs": true,
  "buffCount": { "min": 3, "max": 4 },
  "equipment": { "mainhand": "minecraft:netherite_sword" }
}
```
- `buffCount` ghi nhận để tương thích spec; số buff thực tế random theo
  `autoPets.groupBoss.buffCountMin/Max` trong `gachapet.json`.

## 4. Chỉ số random (đặt trong `gachapet.json`)

```json
{
  "autoPets": {
    "enabled": true,
    "autoPetMaxCount": 400,
    "autoPetDenylist": ["minecraft:ender_dragon", "minecraft:wither"],
    "bossEntities": ["minecraft:warden", "minecraft:elder_guardian"],
    "monsterEntities": [],
    "animalEntities": [],
    "utilBuffPool": ["speed", "haste", "jump_boost", "night_vision",
                     "water_breathing", "fire_resistance", "resistance", "regeneration"],
    "combatBuffPool": ["strength"],
    "groupAnimal":  { "maxHealthMin": 0, "maxHealthMax": 0,  "attackDamageMin": 0, "attackDamageMax": 0,
                      "armorMin": 0, "armorMax": 0, "moveSpeedPercentMin": 0, "moveSpeedPercentMax": 0,
                      "attackSpeedPercentMin": 0, "attackSpeedPercentMax": 0,
                      "buffCountMin": 0, "buffCountMax": 0, "maxAmplifier": 0, "gachaWeight": 10 },
    "groupMonster": { "maxHealthMin": 2, "maxHealthMax": 6,  "attackDamageMin": 1, "attackDamageMax": 4,
                      "armorMin": 0, "armorMax": 4, "moveSpeedPercentMin": 0, "moveSpeedPercentMax": 8,
                      "attackSpeedPercentMin": 0, "attackSpeedPercentMax": 10,
                      "buffCountMin": 1, "buffCountMax": 2, "maxAmplifier": 1, "gachaWeight": 5 },
    "groupBoss":    { "maxHealthMin": 6, "maxHealthMax": 20, "attackDamageMin": 3, "attackDamageMax": 10,
                      "armorMin": 2, "armorMax": 10, "moveSpeedPercentMin": 2, "moveSpeedPercentMax": 15,
                      "attackSpeedPercentMin": 5, "attackSpeedPercentMax": 20,
                      "buffCountMin": 3, "buffCountMax": 4, "maxAmplifier": 2, "gachaWeight": 1 }
  }
}
```

Ý nghĩa chỉ số (đỀU ÁP LÊN CHỦ NHÂN, không phải entity pet):
| Key | Ý nghĩa | Kiểu |
|---|---|---|
| `stat.max_health` | cộng máu tối đa (điểm; 2 = 1 tim) | cộng thẳng |
| `stat.attack_damage` | cộng sát thương | cộng thẳng |
| `stat.armor` | cộng giáp | cộng thẳng |
| `stat.movement_speed_percent` | % tốc độ di chuyển | % |
| `stat.attack_speed_percent` | % tốc độ đánh | % |
| `buff.<effect>` | potion effect khi equipped (0 = mức I) | amplifier |

## 5. Ghi chú an toàn dữ liệu
- Pet admin JSON sai/hỏng/id trùng → bỏ qua file đó + cảnh báo log, không crash.
- Sửa/xóa JSON KHÔNG xóa pet người chơi đã sở hữu (pet nằm trong DB theo UUID).
- Reload: `/rq gachapet reload` (pet MỚI có hiệu lực ngay; xóa pet cần restart vì
  Core không có API unregister — dữ liệu người chơi vẫn nguyên).
