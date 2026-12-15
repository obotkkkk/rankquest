package com.rankquest.thachdau;

/**
 * Kenh thong bao ra ngoai engine. Adapter Minecraft cai dat va tu chuyen sang server thread.
 * Moi phuong thuc chi nhan du lieu thuan Java (chuoi da render, so lieu), khong co class Minecraft.
 */
public interface DuelNotifier {

    /** Chat rieng cho mot nguoi. */
    void chat(String player, String text);

    /** Tin nhan nhieu dong (moi phan tu la mot dong). */
    void chatLines(String player, java.util.List<String> lines);

    /** Hien loi moi co nut bam cho nguoi bi thach. */
    void invite(DuelInvite invite, String challengerName, String targetName,
                boolean canAccept, int targetBalance);

    /** Am thanh rieng cho mot nguoi. */
    void sound(String player, SoundSlot slot);

    /** Thong bao toan server (chi khi bat broadcastResult). */
    void broadcast(String text);

    /** Am thanh cho toan server (chi khi bat broadcastResult va co cau hinh). */
    void broadcastSound(SoundSlot slot);

    /** Bat dau hien thanh dem nguoc cho mot nguoi. */
    void startBossbar(String player, String opponent, long endsAt, long startsAt);

    /** An thanh dem nguoc cua mot nguoi. */
    void stopBossbar(String player);

    /** An toan bo thanh dem nguoc (shutdown). */
    void stopAllBossbars();

    /** Canh bao cho admin dang online (loi migration/recovery...). */
    void adminAlert(String text);

    /** Khong lam gi (test, hoac khi chua co server). */
    DuelNotifier NOOP = new DuelNotifier() {
        @Override
        public void chat(String player, String text) {
        }

        @Override
        public void chatLines(String player, java.util.List<String> lines) {
        }

        @Override
        public void invite(DuelInvite invite, String challengerName, String targetName,
                           boolean canAccept, int targetBalance) {
        }

        @Override
        public void sound(String player, SoundSlot slot) {
        }

        @Override
        public void broadcast(String text) {
        }

        @Override
        public void broadcastSound(SoundSlot slot) {
        }

        @Override
        public void startBossbar(String player, String opponent, long endsAt, long startsAt) {
        }

        @Override
        public void stopBossbar(String player) {
        }

        @Override
        public void stopAllBossbars() {
        }

        @Override
        public void adminAlert(String text) {
        }
    };
}
