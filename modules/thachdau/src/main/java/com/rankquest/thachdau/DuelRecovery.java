package com.rankquest.thachdau;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Khoi phuc cac tran dang do sau khi server tat/crash.
 * Nguyen tac: KHONG BAO GIO tru them Point; chi hoan tien da tru hoac tra thuong con thieu.
 * Moi buoc tien deu idempotent theo khoa va cap nhat cot tien do tuong ung.
 */
public final class DuelRecovery {

    public record Report(int checked, int refundedSides, int drawn, int cancelled,
                         int prizesPaid, int errors, List<String> messages) {
        public Report {
            messages = List.copyOf(messages);
        }

        public boolean clean() {
            return errors == 0;
        }
    }

    private static final String ACTOR = "thachdau-recovery";

    private final DuelRepository repository;
    private final PointGateway points;
    private final long now;

    public DuelRecovery(DuelRepository repository, PointGateway points, long now) {
        this.repository = repository;
        this.points = points;
        this.now = now;
    }

    /** Chay tren thread DB. */
    public Report run() throws SQLException {
        List<String> messages = new ArrayList<>();
        int checked = 0;
        int refunded = 0;
        int drawn = 0;
        int cancelled = 0;
        int prizesPaid = 0;
        int errors = 0;

        for (DuelRow row : repository.incompleteDuels()) {
            checked++;
            int before = refunded;
            try {
                if (row.state() == DuelState.STAKING) {
                    int sides = refundStakes(row, messages);
                    refunded += sides;
                    if (sides < 0) {
                        errors++;
                        continue;
                    }
                    if (repository.cancel(row.id(), DuelReason.RESTART.name(), now)) {
                        cancelled++;
                        messages.add("Tran #" + row.id() + ": huy vi chua bat dau, hoan "
                                + (refunded - before) + " ben");
                    }
                } else {
                    int sides = refundStakes(row, messages);
                    refunded += sides;
                    if (sides < 0) {
                        errors++;
                        continue;
                    }
                    if (repository.markDraw(row.id(), DuelReason.RESTART.name(), now)) {
                        drawn++;
                        messages.add("Tran #" + row.id() + ": hoa do khoi dong lai, hoan "
                                + (refunded - before) + " ben");
                    }
                }
                repository.markCrashHandled(row.id());
            } catch (SQLException e) {
                errors++;
                messages.add("Tran #" + row.id() + ": loi DB " + e.getMessage());
            }
        }

        for (DuelRow row : repository.finishedWithoutPrize()) {
            checked++;
            try {
                DuelMoney.Outcome outcome = DuelMoney.applyOnce(repository, points,
                        row.winner(), row.prize(), DuelKeys.REASON_PRIZE,
                        DuelKeys.prize(row.id(), row.winner()), ACTOR);
                if (outcome == DuelMoney.Outcome.ERROR) {
                    errors++;
                    messages.add("Tran #" + row.id() + ": khong tra duoc thuong, dung lai");
                    continue;
                }
                repository.markPrizePaid(row.id(), row.prize());
                repository.markCrashHandled(row.id());
                prizesPaid++;
                messages.add("Tran #" + row.id() + ": tra thuong " + row.prize()
                        + " point cho " + row.winner());
            } catch (SQLException e) {
                errors++;
                messages.add("Tran #" + row.id() + ": loi DB " + e.getMessage());
            }
        }

        for (DuelRow row : repository.refundsPending()) {
            checked++;
            int before = refunded;
            int sides = refundStakes(row, messages);
            refunded += Math.max(0, sides);
            if (sides < 0) {
                errors++;
                continue;
            }
            try {
                repository.markCrashHandled(row.id());
            } catch (SQLException e) {
                errors++;
                messages.add("Tran #" + row.id() + ": loi DB " + e.getMessage());
                continue;
            }
            messages.add("Tran #" + row.id() + ": hoan not " + (refunded - before) + " ben");
        }

        return new Report(checked, refunded, drawn, cancelled, prizesPaid, errors, messages);
    }

    /**
     * Hoan cuoc cho cac ben da bi tru ma chua hoan.
     *
     * @return so ben vua hoan, hoac -1 khi gap loi (dung han, khong chay tiep)
     */
    private int refundStakes(DuelRow row, List<String> messages) {
        int refunded = 0;
        for (DuelSide side : DuelSide.values()) {
            long staked = row.stakeOf(side);
            if (staked <= 0 || row.refundOf(side) > 0) {
                continue;
            }
            String player = row.nameOf(side);
            DuelMoney.Outcome outcome = DuelMoney.applyOnce(repository, points, player, staked,
                    DuelKeys.REASON_REFUND, DuelKeys.refund(row.id(), player), ACTOR);
            if (outcome == DuelMoney.Outcome.ERROR) {
                messages.add("Tran #" + row.id() + ": khong hoan duoc cuoc cua " + player
                        + ", dung lai");
                return -1;
            }
            try {
                repository.markRefund(row.id(), side, staked);
            } catch (SQLException e) {
                messages.add("Tran #" + row.id() + ": loi ghi cot hoan tien (" + e.getMessage() + ")");
                return -1;
            }
            refunded++;
        }
        return refunded;
    }
}
