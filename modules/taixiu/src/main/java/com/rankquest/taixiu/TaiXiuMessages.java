package com.rankquest.taixiu;

public final class TaiXiuMessages {

    public static final String PREFIX = "§8[§6Tài Xỉu§8] §r";
    public static final String DISABLED = PREFIX + "§cTrò chơi hiện đang tạm đóng.";
    public static final String NO_SESSION = PREFIX + "§cHiện chưa có phiên cược.";
    public static final String BET_LOCKED = PREFIX + "§cPhiên đã khóa cược.";
    public static final String INSUFFICIENT_POINTS = PREFIX + "§cBạn không đủ Point để đặt cược.";
    public static final String BET_ACCEPTED = PREFIX + "§aĐã nhận cược.";
    public static final String BET_DUPLICATE = PREFIX + "§cBạn đã cược trong phiên này.";
    public static final String BET_DAILY_LIMIT = PREFIX + "§cBạn đã chạm giới hạn lỗ trong ngày.";
    public static final String BET_BANK_CLOSED = PREFIX + "§cNhà cái đang tạm đóng.";
    public static final String BET_EXPOSURE_LIMIT = PREFIX + "§cNhà cái không nhận thêm cửa này.";
    public static final String NO_PERMISSION = PREFIX + "§cBạn không có quyền thực hiện thao tác này.";
    public static final String VERIFY_MATCH = "§aKHỚP";
    public static final String VERIFY_MISMATCH = "§cKHÔNG KHỚP";
    public static final String VERIFY_OVERRIDE = "§cADMIN CAN THIỆP";
    public static final String VERIFY_UNAVAILABLE = PREFIX + "§cLệnh này hiện không khả dụng.";
    public static final String VERIFY_NOT_SETTLED = PREFIX + "§ePhiên chưa tất toán; chưa kiểm được.";
    public static final String VERIFY_NOT_FOUND = PREFIX + "§cKhông tìm thấy phiên.";
    public static final String RULES_HONEST = PREFIX
            + "§7Kết quả mỗi phiên được tạo bằng seed ngẫu nhiên lưu trên máy chủ và "
            + "quản trị viên có thể kiểm tra lại; người chơi không tự kiểm chứng được.";

    private TaiXiuMessages() {
    }
}
