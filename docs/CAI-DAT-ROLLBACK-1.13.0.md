# Cài đặt & Rollback — RankQuest 1.13.0

## 1. Cài đặt

1. Build: `./gradlew build --no-daemon` — JAR nằm trong `core/build/libs/` và
   `modules/<module>/build/libs/`.
2. Copy vào `mods/` của server Fabric 1.21.11 (Java 21):
   - `rankquest-core-1.13.0.jar` (bắt buộc)
   - Các module muốn bật: `rankquest-gachapet`, `rankquest-vipshop`, `rankquest-bothi`,
     `rankquest-antrom`, `rankquest-anxin`, `rankquest-shop`, `rankquest-economyshop`,
     `rankquest-rank`, `rankquest-quest`, `rankquest-taixiu`, `rankquest-veso`,
     `rankquest-thachdau`, `rankquest-truyna`, `rankquest-top`, `rankquest-auctionhouse`.
   - `rankquest-vipshop` yêu cầu `rankquest-shop` (đăng ký ô vào Hub /shopgui).
3. Khởi động server → config tự sinh dưới `config/rankquest/`.
4. Sửa config → `/rq <module> reload` (admin) hoặc restart.

## 2. Config mới trong bản này

| File | Module | Lệnh reload |
|---|---|---|
| `config/rankquest/gachapet.json` | Pet/Gacha (thêm mục `autoPets`, `maxPerRarity: 0`) | `/rq gachapet reload` |
| `config/rankquest/pets/*.json` | Pet admin (thêm `group`, `allowGacha`) | `/rq gachapet reload` |
| `config/rankquest/vipshop.json` | Shop VIP | `/rq vipshop reload` |
| `config/rankquest/bothi.json` | Bố thí | `/rq bothi reload` |
| `config/rankquest/antrom.json` | Ăn trộm | `/rq antrom reload` |
| `config/rankquest/anxin.json` | Ăn xin | `/rq anxin reload` |

## 3. Reset config an toàn

```
/rq reset list                 # các module đăng ký reset
/rq reset <module>             # xem trước (không reset)
/rq reset <module> confirm     # backup + khôi phục mặc định JAR + reload
/rq resetall confirm           # tất cả module đã đăng ký
```
- Backup nằm ở `config/rankquest/**/backup/*.bak` — copy đè lại file config + reload
  để ROLLBACK THỦ CÔNG bất cứ lúc nào.
- Reset CHỈ đụng config. Database/Point/Pet/Quest/Vé số/Đấu giá KHÔNG bị động vào.
- Nếu resource mặc định lỗi: lệnh từ chối reset, giữ nguyên config hiện tại.

## 4. Rollback phiên bản (nếu cần)

1. Dừng server.
2. Thay JAR các module bằng bản 1.12.9 cũ (giữ nguyên `config/` và database —
   schema tương thích, không có migration phá vỡ trong 1.13.0).
3. Lưu ý dữ liệu mới: pet v3 có thêm key `stat.*`/`buff.*`/`rolled`/`group` trong
   `core_pets.attributes` — bản cũ bỏ qua các key này (không crash, pet hiển thị theo
   kiểu cũ). Không cần dọn gì.
4. Cờ "đang quay gacha", thưởng chờ trao là trạng thái RAM — mất khi restart (thưởng
   đã được lưu DB TRƯỚC animation nên không mất phần thưởng).

## 5. Lệnh mới nhanh tham khảo

```
/bothi <player> <point>     # chuyển Point (5k, 1.5m...)
/antrom                     # móc Point người gần nhất (10% thành công, fail broadcast)
/anxin                      # kêu xin Point trong bán kính
/vipshop | /shopgui ô 5     # Shop VIP (Thẻ Đổi Tên Pet...)
/rq gachapet clearchests    # xoá rương animation kẹt (admin)
/rq help                    # help tổng
/rq reset <module> confirm  # reset config module
```
