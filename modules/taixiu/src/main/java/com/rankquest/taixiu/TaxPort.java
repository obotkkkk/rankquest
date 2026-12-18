package com.rankquest.taixiu;

/**
 * Cổng tính thuế Tài Xỉu.
 *
 * <p>Engine chỉ hỏi "thuế của khoản thắng này là bao nhiêu"; việc tính thuế và ghi sổ
 * do Core ({@link com.rankquest.api.tax.TaxService} + TransactionService) đảm nhiệm.
 * Nhờ vậy module không tự giữ một hệ thuế song song, và Pet có thể giảm thuế Tài Xỉu.</p>
 *
 * <p>Mặc định (không có Core) dùng công thức cũ trong config để test thuần Java vẫn chạy.</p>
 */
public interface TaxPort {

    /**
     * Thuế phải nộp khi thắng.
     *
     * @param stake       tiền cược gốc
     * @param grossPayout tiền thắng gộp (2 x stake chưa trừ thuế)
     * @param playerName  người chơi
     * @return thuế (Point), 0 nếu không thu
     */
    long taxOnWin(long stake, long grossPayout, String playerName);

    /**
     * Ghi nhận thuế đã thu vào sổ cái sau khi đã trả thưởng (mặc định không làm gì).
     *
     * @param sessionId   phiên Tài Xỉu
     * @param playerName  người chơi
     * @param stake       tiền cược
     * @param grossPayout tiền thắng gộp
     * @param tax         thuế đã trừ khỏi tiền thắng
     */
    default void collect(long sessionId, String playerName, long stake, long grossPayout, long tax) {
    }

    /** Cổng mặc định: thuế theo config cũ (chỉ dùng khi không có Core TaxService). */
    static TaxPort legacy(TaiXiuConfig config) {
        return (stake, grossPayout, playerName) -> {
            if (playerName != null && config.rules.taxBypass.contains(
                    com.rankquest.util.NameKey.of(playerName))) {
                return 0L;
            }
            if (config.rules.taxPercent <= 0) {
                return 0L;
            }
            return Math.addExact(Math.multiplyExact(stake, config.rules.taxPercent), 50L) / 100L;
        };
    }
}
