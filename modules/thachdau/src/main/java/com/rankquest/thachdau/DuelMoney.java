package com.rankquest.thachdau;

/**
 * Thuc hien mot buoc doi Point dung mot lan duy nhat (idempotent theo khoa).
 * Truoc khi cong/tru, tra cuu bang transactions de biet buoc nay da chay chua;
 * loi tra cuu (ERROR) thi dung han, khong doan.
 */
public final class DuelMoney {

    public enum Outcome {
        /** Giao dich vua duoc ghi trong lan nay. */
        APPLIED,
        /** Da co giao dich voi khoa nay tu truoc (vd. crash sau khi ghi). */
        ALREADY_DONE,
        /** Loi: khong ro da ghi hay chua, phai dung lai. */
        ERROR
    }

    private DuelMoney() {
    }

    /** Tra cuu giao dich Point theo khoa idempotency. */
    @FunctionalInterface
    public interface EconomyLookup {
        DuelRepository.RecoveryLookup find(String key);
    }

    public static Outcome applyOnce(DuelRepository repository, PointGateway points,
                                    String player, long amount, String reason, String key,
                                    String actor) {
        return applyOnce(repository::findEconomyTransaction, points, player, amount, reason,
                key, actor);
    }

    public static Outcome applyOnce(EconomyLookup economyLookup, PointGateway points,
                                    String player, long amount, String reason, String key,
                                    String actor) {
        if (player == null || player.isBlank()) {
            return Outcome.ERROR;
        }
        if (amount == 0L) {
            return Outcome.ERROR;
        }
        if (amount > Integer.MAX_VALUE || amount < -Integer.MAX_VALUE) {
            return Outcome.ERROR;
        }
        int value = (int) amount;
        DuelRepository.RecoveryLookup lookup = economyLookup.find(key);
        switch (lookup.status()) {
            case ERROR -> {
                return Outcome.ERROR;
            }
            case FOUND -> {
                DuelRepository.EconomyTransaction tx = lookup.transaction();
                if (tx == null || tx.amount() != value
                        || !com.rankquest.util.NameKey.same(tx.player(), player)) {
                    return Outcome.ERROR;
                }
                return Outcome.ALREADY_DONE;
            }
            case NOT_FOUND -> {
                boolean ok = points.add(player, value, reason, key, actor);
                return ok ? Outcome.APPLIED : Outcome.ERROR;
            }
            default -> {
                return Outcome.ERROR;
            }
        }
    }
}
