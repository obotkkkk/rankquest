package com.rankquest.taixiu;

public interface TaiXiuNotifier {

    void broadcast(String message);

    void send(String playerName, String message);

    void adminAlert(String message);

    void updateBossbar(long sessionId, long openedAt, long closesAt);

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
        public void updateBossbar(long sessionId, long openedAt, long closesAt) {
        }

        @Override
        public void clearBossbar() {
        }
    };
}
