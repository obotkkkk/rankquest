package com.rankquest.giveaway;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Logic giveaway thuần túy (không Minecraft/DB) — test được.
 *
 * <p>Quy tắc phân phát (KHÔNG nhân đôi gì cả):</p>
 * <ul>
 *   <li>Item: mỗi stack deposit được CHIA ĐỀU theo đơn vị (1 item/1 người, round-robin)
 *       — hết hàng thì người sau không nhận món đó, KHÔNG nhân bản.</li>
 *   <li>Point: tổng Point chia đều cho số người nhận (tròn xuống, tối thiểu 1);
 *       nguồn Point lấy từ VÍ ADMIN lúc phát (không tạo Point từ hư không).</li>
 *   <li>winnerCount = 0 → TẤT CẢ người đã tham gia đều nhận (vẫn chia như trên).</li>
 *   <li>winnerCount > 0 → random đúng N người TRONG những người đã tham gia.</li>
 * </ul>
 */
public final class GiveawayLogic {

    private GiveawayLogic() {
    }

    /** Random N người từ danh sách người tham gia (không trùng). N <= 0 → tất cả. */
    public static <T> List<T> pickWinners(List<T> participants, int winnerCount, RandomGenerator rnd) {
        if (participants == null || participants.isEmpty()) {
            return List.of();
        }
        List<T> pool = new ArrayList<>(participants);
        java.util.Collections.shuffle(pool, new java.util.Random(rnd.nextLong()));
        if (winnerCount <= 0 || winnerCount >= pool.size()) {
            return pool;
        }
        return pool.subList(0, winnerCount).stream().toList();
    }

    /** Chia 1 stack (count) cho winnerCount người: trả về số unit MỖI người theo vị trí
     *  (index trong danh sách winner); hết hàng -> 0. Không nhân bản. */
    public static int shareCount(int totalCount, int winnerCount, int winnerIndex) {
        if (totalCount <= 0 || winnerCount <= 0 || winnerIndex < 0 || winnerIndex >= winnerCount) {
            return 0;
        }
        if (totalCount >= winnerCount) {
            int base = totalCount / winnerCount;
            int remainder = totalCount % winnerCount;
            return base + (winnerIndex < remainder ? 1 : 0);
        }
        // Ít hơn số người: chỉ winnerIndex < totalCount được 1 unit
        return winnerIndex < totalCount ? 1 : 0;
    }

    /** Point mỗi người (tổng chia đều, tròn xuống, tối thiểu 1 nếu tổng >= số người). */
    public static long pointPerWinner(long totalPoint, int winnerCount) {
        if (totalPoint <= 0 || winnerCount <= 0) {
            return 0;
        }
        return Math.max(0, totalPoint / winnerCount);
    }

    /** Đầu vào số người nhận hợp lệ (>= 0). */
    public static boolean validWinnerCount(int n) {
        return n >= 0 && n <= 1000;
    }

    /** Đầu vào thời gian hợp lệ (giây, 10..86400). */
    public static boolean validDurationSec(int sec) {
        return sec >= 10 && sec <= 86_400;
    }
}
