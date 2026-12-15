package com.rankquest.rank;

import java.util.List;
import java.util.function.Consumer;

/** Facade công khai để module cửa hàng sử dụng tính năng vé/rank tự tạo của module rank. */
public final class RankShopApi {

    private final RankManager ranks;

    public RankShopApi(RankManager ranks) {
        this.ranks = ranks;
    }

    public static RankShopApi create() {
        return new RankShopApi(RankQuestRank.manager());
    }

    public List<TicketDef> tickets() {
        TicketStore store = ranks.ticketStore();
        return store == null ? List.of() : store.enabled();
    }

    public TicketDef ticket(String id) {
        TicketStore store = ranks.ticketStore();
        return store == null ? null : store.byId(id);
    }

    public boolean isBot(String playerName) {
        return ranks.isBot(playerName);
    }

    public int ticketsOwned(String playerName, String ticketId) {
        return ranks.ticketsOwned(playerName, ticketId);
    }

    public void buyTicket(String playerName, String ticketId, int amount, Consumer<String> reply) {
        ranks.buyTicket(playerName, ticketId, amount, reply);
    }

    public String createCustomRank(String playerName, String ticketId, String customName) {
        return ranks.createCustomRankFromTicket(playerName, ticketId, customName);
    }
}
