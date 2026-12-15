package com.rankquest.thachdau;

/**
 * Su kien trong tran. Adapter day vao hang doi, engine xu ly theo lo cuoi tick
 * de hai nguoi cung thua trong mot tick van ra HOA.
 */
public sealed interface DuelEvent {

    /** Nguoi choi cua su kien (ten goc, engine tu chuan hoa). */
    String player();

    /** Nguoi choi chet; killer la ten nguoi choi neu co (null khi bi mob/nguyen nhan khac). */
    record Death(String player, String killer) implements DuelEvent {
    }

    /** Nguoi choi thoat game. */
    record Quit(String player) implements DuelEvent {
    }

    /** Nguoi choi no totem. */
    record TotemPop(String player) implements DuelEvent {
    }

    /** Nguoi choi doi che do choi (sang creative/spectator). */
    record GamemodeChange(String player) implements DuelEvent {
    }

    /** Server dang tat: khong tinh thua. */
    record Shutdown() implements DuelEvent {
        @Override
        public String player() {
            return "";
        }
    }
}
