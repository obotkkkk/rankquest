package com.rankquest.taixiu;

import java.util.List;

public interface TaiXiuEventPublisher {

    boolean enabledFor(String event);

    String payload(String event, String eventId, TaiXiuRepository.SessionRecord session,
                   List<TaiXiuRepository.BetRecord> bets, long sentAt);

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
