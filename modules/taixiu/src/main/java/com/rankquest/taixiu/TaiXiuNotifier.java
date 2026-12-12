package com.rankquest.taixiu;

public interface TaiXiuNotifier {

    enum Sound {
        SESSION_OPENED,
        BET_ACCEPTED,
        BETTING_LOCKED,
        RESULT,
        SESSION_VOIDED
    }

    void broadcast(String message);

    void send(String playerName, String message);

    void adminAlert(String message);

    void updateBossbar(long sessionId, long openedAt, long closesAt, long now,
                       long taiStake, long xiuStake);

    default void playSound(Sound sound) {
    }

    default void playSoundTo(String playerName, Sound sound) {
    }

    void clearBossbar();

    TaiXiuNotifier NOOP = new TaiXiuNotifier() {
        @Override
        public void broadcast(String message) {
        }

        @Override
        public void send(String playerName, String message) {
        }

        @Override
        public void adminAlert(String message) {
        }

        @Override
        public void updateBossbar(long sessionId, long openedAt, long closesAt, long now,
                                  long taiStake, long xiuStake) {
        }

        @Override
        public void clearBossbar() {
        }
    };
}
