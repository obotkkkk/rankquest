package com.rankquest.thachdau;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Cau hinh module thach dau (file config/rankquest/thachdau/config.json).
 * Thuan Java, khong phu thuoc Minecraft.
 */
public final class ThachDauConfig {

    /** Bat/tat toan bo tinh nang thach dau. */
    public boolean enabled = true;

    public Request request = new Request();
    public Duel duel = new Duel();
    public Sounds sounds = new Sounds();
    public Messages messages = new Messages();

    /** Loi moi va cooldown. */
    public static final class Request {

        /** Thoi gian mot loi moi con hieu luc (giay). */
        public int timeoutSeconds = 60;

        /** Thoi gian cho giua 2 lan gui loi moi cua cung nguoi choi (giay). */
        public int cooldownSeconds = 30;
    }

    /** Tham so tran dau. */
    public static final class Duel {

        /** Thoi gian toi da cua tran (phut). */
        public int durationMinutes = 60;

        /** Phi he thong tinh tren tong giai (phan tram). */
        public int feePercent = 5;

        /** Muc cuoc toi thieu (point). */
        public long minAmount = 100L;

        /** Muc cuoc toi da (point). */
        public long maxAmount = 1_000_000L;

        /** No totem trong tran thi tinh thua. */
        public boolean loseOnTotemPop = true;

        /** Thong bao ket qua ra toan server. */
        public boolean broadcastResult = false;
    }

    /** Am thanh cho tung su kien; null = tat. */
    public static final class Sounds {

        public SoundSpec request = new SoundSpec("minecraft:block.note_block.pling", 1.0f, 1.0f);
        public SoundSpec accepted = new SoundSpec("minecraft:ui.toast.challenge_complete", 1.0f, 1.0f);
        public SoundSpec rejected = new SoundSpec("minecraft:entity.villager.no", 1.0f, 1.0f);
        public SoundSpec win = new SoundSpec("minecraft:entity.player.levelup", 1.0f, 1.0f);
        public SoundSpec lose = new SoundSpec("minecraft:entity.wither.death", 0.5f, 1.0f);
        public SoundSpec draw = new SoundSpec("minecraft:block.note_block.bell", 1.0f, 1.0f);
        public SoundSpec broadcast = null;

        public Sounds copy() {
            Sounds other = new Sounds();
            other.request = copyOf(request);
            other.accepted = copyOf(accepted);
            other.rejected = copyOf(rejected);
            other.win = copyOf(win);
            other.lose = copyOf(lose);
            other.draw = copyOf(draw);
            other.broadcast = copyOf(broadcast);
            return other;
        }

        private static SoundSpec copyOf(SoundSpec spec) {
            return spec == null ? null : spec.copy();
        }
    }

    /**
     * Toan bo cau chu gui cho nguoi choi.
     * Cho phep placeholder trong ngoac nhon, xem {@link DuelMessages#PLACEHOLDERS}.
     */
    public static final class Messages {

        // --- loi / kiem tra ---
        public String errorDisabled = "§cThách đấu đang tạm đóng.";
        public String errorSelf = "§cBạn không thể thách đấu chính mình.";
        public String errorOffline = "§cNgười chơi đó không online.";
        public String errorPvpOff = "§cPvP đang tắt nên không thể thách đấu.";
        public String errorGamemode = "§cChỉ người chơi ở chế độ Sinh tồn hoặc Phiêu lưu mới thách đấu được.";
        public String errorParticipate = "§cBạn không được phép tham gia thách đấu.";
        public String errorBusySelf = "§cBạn đang trong một trận thách đấu.";
        public String errorBusyTarget = "§c{opponent} đang trong một trận thách đấu.";
        public String errorPendingSelf = "§cBạn đã có lời mời thách đấu đang chờ.";
        public String errorPendingTarget = "§c{opponent} đã có lời mời thách đấu đang chờ.";
        public String errorAmount = "§cSố point phải trong khoảng §e{min}§c - §e{max}§c.";
        public String errorInsufficient = "§cBạn cần §e{amount}§c point, hiện có §e{balance}§c.";
        public String errorCooldown = "§cChờ §e{seconds}s§c nữa mới gửi được lời mời tiếp.";
        public String errorNoInvite = "§cBạn không có lời mời thách đấu nào.";
        public String errorInviteGone = "§cLời mời đã hết hạn hoặc không còn hiệu lực.";
        public String errorNotAdmin = "§cBạn không có quyền dùng lệnh này.";

        // --- loi moi ---
        public String requestSent = "§7Đã gửi lời mời thách đấu tới §e{opponent}§7 với §e{amount} point§7.";
        public String requestLine = "§e{challenger} §7thách đấu bạn với §e{amount} point§7!";
        public String requestExpireLine = "§7Lời mời hết hạn sau §e{seconds}s§7. Bấm nút bên dưới để trả lời.";
        public String acceptButton = "§a[Chấp nhận]";
        public String acceptHover = "Bấm để chấp nhận §8· §7cần §e{amount} point";
        public String acceptHoverNoMoney = "Không đủ point (cần {amount}, hiện có {balance})";
        public String acceptButtonDisabled = "§7[Chấp nhận]";
        public String rejectButton = "§c[Từ chối]";
        public String rejectHover = "Bấm để từ chối lời mời.";

        // --- phan hoi loi moi ---
        public String rejectedChallenger = "§c{opponent} đã từ chối thách đấu.";
        public String rejectedChallenged = "§7Bạn đã từ chối lời mời của §e{opponent}§7.";
        public String cancelled = "§7Bạn đã rút lời mời thách đấu.";
        public String expiredChallenger = "§cLời mời tới §e{opponent}§c đã hết hạn.";
        public String expiredChallenged = "§7Lời mời từ §e{opponent}§7 đã hết hạn.";

        // --- bat dau tran ---
        public String acceptedBroadcast = "§8§m                                        §r\n"
                + "§eNgười chơi §f{challenger}§e đã thách đấu §f{challenged}\n"
                + "§eTổng tiền thưởng: §f{prize} point\n"
                + "§8§m                                        §r";

        // --- ket qua ---
        public String winChallenger = "§8§m                                        §r\n"
                + "§aThách đấu thành công\n"
                + "§7Chúc mừng §f{winner}§7 đã chiến thắng\n"
                + "§7Thưởng §e{prize} point\n"
                + "§8§m                                        §r";
        public String winChallenged = "§8§m                                        §r\n"
                + "§aThách đấu thành công\n"
                + "§7Chúc mừng bạn đã chiến thắng §f{loser}\n"
                + "§7Thưởng §e{prize} point\n"
                + "§8§m                                        §r";
        public String lose = "§8§m                                        §r\n"
                + "§cBạn đã khiêu chiến thất bại\n"
                + "§7Lý do: §f{reason}\n"
                + "§7Phạt §e{stake} point\n"
                + "§8§m                                        §r";
        public String loseKilled = "§8§m                                        §r\n"
                + "§c{loser} đã bị tiêu diệt bởi {winner}\n"
                + "§7Phạt §e{stake} point\n"
                + "§8§m                                        §r";
        public String draw = "§eHoà! §7{reason}. Đã hoàn lại §e{stake} point§7.";
        public String broadcastResult = "§e{winner}§7 đã thắng thách đấu với §e{loser}§7 · thưởng §e{prize} point";

        // --- nhan ly do ---
        public String reasonQuit = "thoát game";
        public String reasonTotem = "nổ totem";
        public String reasonDeath = "tử vong";
        public String reasonBothDown = "cả hai cùng gục";
        public String reasonTimeUp = "hết giờ";
        public String reasonAdmin = "bị huỷ bởi quản trị viên";
        public String reasonGamemode = "đổi chế độ chơi";
        public String reasonRestart = "khởi động lại server";
        public String reasonStakeFailed = "không trừ được tiền cược";

        // --- bossbar / thong tin ---
        public String bossbar = "Thách đấu với §e{opponent}§8 · §7còn §e{time}";
        public String infoHeader = "§8§m                                        §r";
        public String infoState = "§7Trạng thái module: §f{state}§7 · phí §f{fee}%§7 · cược §f{min}§7-§f{max}§7 · thời lượng §f{duration} phút";
        public String infoNoDuel = "§7Bạn không ở trong trận thách đấu nào.";
        public String infoIdle = "§7Hiện không có trận thách đấu nào.";
        public String errorModuleClosed = "§cModule thách đấu đang khởi động hoặc đang đóng.";
        public String errorBusy = "§cKhông xử lý được lúc này, thử lại sau.";
        public String errorBot = "§cKhông thể thách đấu người chơi này.";
        public String errorOfflineTarget = "§cĐối thủ đã thoát game, không thể bắt đầu trận.";
        public String adminCancelled = "§cTrận thách đấu của bạn đã bị huỷ bởi quản trị viên.";
        public String adminDrawn = "§eĐã huỷ trận #%s và hoàn tiền cho cả hai bên.";
        public String adminNotFound = "§cKhông tìm thấy trận đang mở của người chơi này.";
        public String adminQueued = "§eTrận #%s đang khoá cuộc, sẽ huỷ ngay khi chốt xong.";
        public String adminState = "§7Module thách đấu: §f%s§7 · trận đang mở: §f%s";
        public String adminReloaded = "§aĐã nạp lại cấu hình thách đấu.";
        public String infoDuel = "§7Đang thách đấu với §e{opponent}§7 · cược §e{stake}§7 · thưởng §e{prize}§7 · còn §e{time}";

        public static Messages defaults() {
            return new Messages();
        }
    }

    /**
     * Sua cac gia tri sai/rong ve mac dinh hoac gia tri hop le.
     * Tra ve danh sach thay doi dang "truong: cu -> moi (ly do)"; rong = khong sua gi.
     */
    public List<String> normalize() {
        List<String> changes = new ArrayList<>();
        if (request == null) {
            request = new Request();
            changes.add("request: (thieu) -> (mac dinh)");
        }
        if (duel == null) {
            duel = new Duel();
            changes.add("duel: (thieu) -> (mac dinh)");
        }
        if (sounds == null) {
            sounds = new Sounds();
            changes.add("sounds: (thieu) -> (mac dinh)");
        }
        if (messages == null) {
            messages = new Messages();
            changes.add("messages: (thieu) -> (mac dinh)");
        }

        Request defaultRequest = new Request();
        request.timeoutSeconds = clampInt("request.timeoutSeconds", request.timeoutSeconds,
                defaultRequest.timeoutSeconds, 5, 3600, true, changes);
        request.cooldownSeconds = clampInt("request.cooldownSeconds", request.cooldownSeconds,
                defaultRequest.cooldownSeconds, 0, 3600, false, changes);

        Duel defaultDuel = new Duel();
        duel.durationMinutes = clampInt("duel.durationMinutes", duel.durationMinutes,
                defaultDuel.durationMinutes, 1, 1440, true, changes);
        duel.feePercent = clampInt("duel.feePercent", duel.feePercent,
                defaultDuel.feePercent, 0, 100, false, changes);
        duel.minAmount = clampLong("duel.minAmount", duel.minAmount,
                defaultDuel.minAmount, 1L, 1_000_000_000L, true, changes);
        duel.maxAmount = clampLong("duel.maxAmount", duel.maxAmount,
                defaultDuel.maxAmount, 1L, 1_000_000_000L, true, changes);
        if (duel.maxAmount < duel.minAmount) {
            long oldMax = duel.maxAmount;
            duel.maxAmount = duel.minAmount;
            changes.add("duel.maxAmount: " + oldMax + " -> " + duel.maxAmount
                    + " (nho hon minAmount)");
        }

        fillMessageDefaults(changes);
        return changes;
    }

    private void fillMessageDefaults(List<String> changes) {
        Messages defaults = Messages.defaults();
        for (Field field : Messages.class.getFields()) {
            if (field.getType() != String.class) {
                continue;
            }
            try {
                Object value = field.get(messages);
                if (value == null || ((String) value).isBlank()) {
                    field.set(messages, field.get(defaults));
                    changes.add("messages." + field.getName() + ": (rong) -> (mac dinh)");
                }
            } catch (IllegalAccessException e) {
                changes.add("messages." + field.getName() + ": (khong doc duoc) -> (mac dinh)");
            }
        }
    }

    private static int clampInt(String key, int value, int fallback, int min, int max,
                                boolean zeroIsUnset, List<String> changes) {
        if (zeroIsUnset && value == 0) {
            changes.add(key + ": 0 -> " + fallback + " (0 = chua dat, dung mac dinh)");
            return fallback;
        }
        if (value < min || value > max) {
            int fixed = Math.max(min, Math.min(max, value));
            changes.add(key + ": " + value + " -> " + fixed
                    + " (ngoai khoang " + min + ".." + max + ")");
            return fixed;
        }
        return value;
    }

    private static long clampLong(String key, long value, long fallback, long min, long max,
                                  boolean zeroIsUnset, List<String> changes) {
        if (zeroIsUnset && value == 0L) {
            changes.add(key + ": 0 -> " + fallback + " (0 = chua dat, dung mac dinh)");
            return fallback;
        }
        if (value < min || value > max) {
            long fixed = Math.max(min, Math.min(max, value));
            changes.add(key + ": " + value + " -> " + fixed
                    + " (ngoai khoang " + min + ".." + max + ")");
            return fixed;
        }
        return value;
    }
}
