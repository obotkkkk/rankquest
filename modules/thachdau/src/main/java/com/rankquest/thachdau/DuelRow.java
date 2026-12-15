package com.rankquest.thachdau;

/**
 * Mot dong cua bang thachdau_duels.
 * Cac cot stake_a/stake_b/refund_a/refund_b/prize_paid la so tien da thuc su doi,
 * dung lam moc khoi phuc sau crash (khong dua vao config).
 */
public record DuelRow(
        long id,
        String challenger,
        String challenged,
        long amount,
        long fee,
        long prize,
        DuelState state,
        long stakeA,
        long stakeB,
        long prizePaid,
        long refundA,
        long refundB,
        String winner,
        String loser,
        String resultReason,
        int crashCount,
        long createdAt,
        Long startsAt,
        Long endsAt,
        Long endedAt) {

    public long stakeOf(DuelSide side) {
        return side == DuelSide.A ? stakeA : stakeB;
    }

    public long refundOf(DuelSide side) {
        return side == DuelSide.A ? refundA : refundB;
    }

    public String nameOf(DuelSide side) {
        return side == DuelSide.A ? challenger : challenged;
    }

    public String opponentOf(String player) {
        return com.rankquest.util.NameKey.same(player, challenger) ? challenged : challenger;
    }

    public long totalStake() {
        return stakeA + stakeB;
    }
}
