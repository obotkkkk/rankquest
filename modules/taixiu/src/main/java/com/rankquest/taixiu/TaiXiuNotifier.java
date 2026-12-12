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

    default void playSound(Sound sound) {
    }

    default void playSoundTo(String playerName, Sound sound) {
    }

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
    };
}
