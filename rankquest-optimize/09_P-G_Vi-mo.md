# P-G. Vi mô (chỉ làm sau khi A–F xong và đo vẫn còn đáng kể)

(Đọc `00_KICKOFF.md` trước: ràng buộc cứng + format báo cáo. Mỗi bước = 1 commit riêng, build + test xanh rồi mới sang bước sau.)

- `PlacedBlocks`: thay key String (`dimension + "@" + x...`) bằng key long đóng gói (BlockPos.asLong +
  chỉ số dimension) để tránh allocation mỗi lần đặt/phá block.
- Giảm nối chuỗi/format lặp trong đường nóng; chuyển hằng số Component sang static.
