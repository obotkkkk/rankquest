package com.rankquest.rank;

/**
 * Xử lý text prefix rank an toàn - giữ nguyên khoảng trắng, màu và ký tự đặc biệt.
 *
 * <p><b>Nguyên nhân lỗi "[ dev ] jokhehe" hiển thị thành "[dejokhehe":</b> các vị trí
 * cắt/gắn chuỗi prefix cũ xử lý mã màu {@code §} theo cặp 2 ký tự cứng nhắc và cắt theo
 * ĐỘ DÀI THÔ (gồm cả mã màu). Khi prefix chứa nhiều mã màu + khoảng trắng (vd
 * {@code §8[§7 dev §8] §7}), việc cắt sai chỗ/nhầm cặp làm mất chữ, mất khoảng trắng,
 * mất dấu ngoặc và dính prefix vào username.</p>
 *
 * <p>Quy tắc sửa (SPEC III):</p>
 * <ul>
 *   <li>Không bao giờ trim/strip khoảng trắng BÊN TRONG prefix.</li>
 *   <li>Mã màu {@code §} luôn đi theo cặp §+code; hỗ trợ cả mã hex {@code §x§R§R§G§G§B§B}.</li>
 *   <li>Không xoá bất kỳ ký tự chữ nào (kể cả 'v' trong "dev").</li>
 *   <li>Cắt ngắn (nametag) đếm theo số ký tự NHÌN THẤY, không đếm mã màu, không cắt
 *       giữa một cặp mã màu, luôn kết thúc bằng {@code §r} để không loang màu.</li>
 *   <li>Prefix và username luôn cách nhau bởi khoảng trắng tách thành component riêng
 *       nên không bao giờ dính vào nhau.</li>
 * </ul>
 */
public final class PrefixText {

    private PrefixText() {
    }

    /**
     * Làm sạch prefix hiển thị: chỉ bỏ ký tự {@code §} LƠ LỬNG cuối chuỗi (không có code
     * theo sau - nó có thể "ăn" ký tự đầu của username khi ghép chuỗi), giữ nguyên
     * toàn bộ khoảng trắng, chữ số, ký tự đặc biệt và mã màu hợp lệ.
     */
    public static String sanitize(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(prefix.length());
        for (int i = 0; i < prefix.length(); i++) {
            char c = prefix.charAt(i);
            if (c == '§') {
                if (i + 1 < prefix.length()) {
                    sb.append(c).append(prefix.charAt(i + 1));
                    i++;
                }
                // § lở lửng cuối chuỗi -> bỏ (phòng việc ăn ký tự sau khi ghép)
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Cắt ngắn prefix cho nametag/tab: tối đa {@code maxVisible} ký tự nhìn thấy,
     * mã màu không tính vào giới hạn và không bao giờ bị cắt giữa cặp.
     * Luôn kết thúc bằng {@code §r} khi bị cắt để màu không loang xuống tên.
     */
    public static String truncate(String prefix, int maxVisible) {
        String clean = sanitize(prefix);
        if (visibleLength(clean) <= maxVisible) {
            return clean;
        }
        StringBuilder sb = new StringBuilder();
        int visible = 0;
        for (int i = 0; i < clean.length() && visible < maxVisible; i++) {
            char c = clean.charAt(i);
            if (c == '§' && i + 1 < clean.length()) {
                // giữ nguyên cặp mã màu - không tính vào giới hạn hiển thị
                sb.append(c).append(clean.charAt(i + 1));
                i++;
                continue;
            }
            sb.append(c);
            visible++;
        }
        // Kết thúc sạch bằng reset màu
        sb.append("§r");
        return sb.toString();
    }

    /** Số ký tự nhìn thấy (bỏ mã màu). */
    public static int visibleLength(String text) {
        if (text == null) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '§' && i + 1 < text.length()) {
                i++;
                continue;
            }
            n++;
        }
        return n;
    }

    /**
     * Ghép prefix + tên người chơi cho chat: prefix giữ nguyên (kể cả khoảng trắng
     * trong "[ dev ]"), sau đó MỘT khoảng trắng phân tách, rồi "<tên> ".
     * Trả về chuỗi plain để test; phía game dùng component tương ứng.
     */
    public static String chatPlain(String prefix, String playerName) {
        String clean = sanitize(prefix);
        String sep = clean.isEmpty() || clean.endsWith(" ") ? "" : " ";
        return clean + sep + "<" + playerName + "> ";
    }
}
