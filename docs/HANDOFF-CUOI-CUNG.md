# RankQuest — BÀN GIAO CUỐI (Codespace tắt 2026-12-20)

## Trạng thái server pikamc (libeccio)
- Đang chạy: bộ 17 JAR 1.13.7 (đã verify remap + kích thước)
- Release chính thức: https://github.com/obotkkkk/rankquest/releases/tag/v1.13.7
- server.properties: online-mode=false, enforce-secure-profile=false (fix không chat #1)
- Geyser: notify-on-new-bedrock-update=false
- Startup flags: -Xms1000M -Xmx6000M (RAM panel theo dùng thật)

## Việc cần làm sau restart
1. `/rq gachapet clampall` — kẹp 24 pet cũ về trần (backup DB tự tạo)
2. Kiểm tra `/shopvip` có Thẻ Đổi Tên Pet
3. Kiểm tra chat hoạt động

## Nguyên nhân các lỗi đã xử (ghi nhớ)
- KHÔNG CHAT ĐƯỢC toàn server = Giveaway wrapper ALLOW_CHAT_MESSAGE trả
  handleChat=false ("không xử lý") làm quyền ALLOW → hủy chat TẤT CẢ. Fix: `return !swallowed`
- Server treo 2 lần: storage/host node (watchdog core sẽ ghi stack nếu chỉ thread chính treo)
- Crash thiếu core = jar 22 byte do upload đứt — LUÔN verify kích thước sau upload
- enforce-secure-profile=true + offline mode = client không gửi chat, log sạch

## Để sau
- CHATDBG log còn bật (tìm "CHATDBG" trong core/rank/gachapet/giveaway) — gỡ khi ổn định
- SFTP password đã lộ trong chat — ĐỔI trong panel pikamc
- stop Codespace: dùng nút Stop trên GitHub (repo → Code → Codespaces) hoặc `gh codespace stop`
