package com.rankquest.thachdau.mc;

import java.util.function.Consumer;

/**
 * Hook tinh cho mixin totem: mixin CHI goi {@link #onTotemPop(String)},
 * khong co logic game/DB/tien o day. Adapter gan sink luc khoi dong.
 */
public final class TotemHook {

    private static volatile Consumer<String> sink = name -> {
    };

    private TotemHook() {
    }

    public static void install(Consumer<String> consumer) {
        sink = consumer == null ? name -> {
        } : consumer;
    }

    public static void uninstall() {
        sink = name -> {
        };
    }

    /** Goi tu mixin khi nguoi choi no totem. */
    public static void onTotemPop(String playerName) {
        Consumer<String> current = sink;
        if (current != null && playerName != null && !playerName.isBlank()) {
            current.accept(playerName);
        }
    }
}
