package com.rankquest.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Registry tự-cứu trạng thái "nuốt chat": mỗi module đăng ký một hàm xoá pending
 * theo UUID người chơi ({@code /rq clearchat}). Trả về true nếu trước đó player
 * đang kẹt (để báo kết quả chính xác).
 *
 * <p>Nền tảng: lệnh command KHÔNG đi qua listener chat nên luôn dùng được kể cả khi
 * người chơi đang bị nuốt chat.</p>
 */
public final class ChatPendingRegistry {

    private static final Map<String, Function<UUID, Boolean>> CLEARERS = new LinkedHashMap<>();

    private ChatPendingRegistry() {
    }

    /** Đăng ký (idempotent - đăng ký lại ghi đè). */
    public static synchronized void register(String moduleId, Function<UUID, Boolean> clearer) {
        if (moduleId != null && clearer != null) {
            CLEARERS.put(moduleId, clearer);
        }
    }

    /** Xoá pending của 1 người chơi ở TẤT CẢ module đã đăng ký. */
    public static List<String> clearAll(UUID playerId) {
        List<String> hadPending = new java.util.ArrayList<>();
        for (Map.Entry<String, Function<UUID, Boolean>> e : CLEARERS.entrySet()) {
            try {
                if (e.getValue().apply(playerId)) {
                    hadPending.add(e.getKey());
                }
            } catch (RuntimeException ignored) {
                // module lỗi không chặn các module khác
            }
        }
        return hadPending;
    }

    public static synchronized List<String> registeredModules() {
        return List.copyOf(CLEARERS.keySet());
    }
}
