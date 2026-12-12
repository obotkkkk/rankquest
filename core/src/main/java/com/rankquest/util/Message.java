package com.rankquest.util;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

/** Gui thong bao cho nguoi choi, khong ghi vao log (tranh spam console). */
public final class Message {

    private Message() {
    }

    public static void line(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }

    public static void chat(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }

    /** Thong bao "chua mo" cho cac lenh da dang ky nhung chua co logic. */
    public static int soon(CommandSourceStack source, String cmd, String phase) {
        source.sendSuccess(() -> Component.literal("§e" + cmd + " §7- chưa mở, sẽ có ở §e" + phase + "§7."), false);
        return 1;
    }

    public static int noPermission(CommandSourceStack source) {
        source.sendFailure(Component.literal("§cBạn không có quyền quản trị RankQuest."));
        return 0;
    }
}
