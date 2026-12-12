package com.rankquest.taixiu;

import java.util.List;

public interface TaiXiuEventPublisher {

    boolean enabledFor(String event);

    String payload(String event, String eventId, TaiXiuRepository.SessionRecord session,
                   List<TaiXiuRepository.BetRecord> bets, long sentAt);

    /** Ket qua da chot luc mo phien (dice suy ra tu seed ngay khi tao phien). */
    default String predeterminedPayload(String eventId, TaiXiuRepository.SessionRecord session,
                                        ProvablyFair.Dice dice, long sentAt) {
        throw new IllegalStateException("Webhook event publishing is disabled");
    }

    TaiXiuEventPublisher DISABLED = new TaiXiuEventPublisher() {
        @Override
        public boolean enabledFor(String event) {
            return false;
        }

        @Override
        public String payload(String event, String eventId,
                              TaiXiuRepository.SessionRecord session,
                              List<TaiXiuRepository.BetRecord> bets, long sentAt) {
            throw new IllegalStateException("Webhook event publishing is disabled");
        }
    };
}
