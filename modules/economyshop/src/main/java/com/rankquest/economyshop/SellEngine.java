package com.rankquest.economyshop;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Kế hoạch bán đơn giản theo danh sách (registry id, số lượng) — dùng cho test và tính toán. */
public final class SellEngine {
    public interface EconomyGateway {
        boolean credit(String playerName, BigDecimal amount, String idempotencyKey);
    }

    public record Entry(String registryId, int count) {
        public Entry {
            Objects.requireNonNull(registryId);
            if (count < 0) throw new IllegalArgumentException("count không được âm");
        }
    }

    public record Plan(BigDecimal total, int soldCount) {
    }

    public record Outcome(boolean ok, BigDecimal total, int soldCount, int returnedCount) {
        public static Outcome fail(int returnedCount) {
            return new Outcome(false, BigDecimal.ZERO, 0, returnedCount);
        }
    }

    private final EconomyShopConfig config;

    public SellEngine(EconomyShopConfig config) {
        this.config = Objects.requireNonNull(config);
    }

    public Plan plan(List<Entry> entries) {
        BigDecimal total = BigDecimal.ZERO;
        int sold = 0;
        for (Entry entry : entries) {
            BigDecimal price = config.sellPriceForItemId(entry.registryId());
            if (price != null && price.signum() > 0 && entry.count() > 0) {
                total = total.add(price.multiply(BigDecimal.valueOf(entry.count())));
                sold += entry.count();
            }
        }
        return new Plan(total.stripTrailingZeros(), sold);
    }

    public Outcome execute(String playerName, List<Entry> entries, EconomyGateway gateway,
                           String idempotencyKey) {
        Plan plan = plan(entries);
        int returned = entries.stream().mapToInt(entry -> {
            BigDecimal price = config.sellPriceForItemId(entry.registryId());
            return price == null || price.signum() <= 0 ? entry.count() : 0;
        }).sum();
        if (plan.soldCount() == 0) {
            return new Outcome(true, BigDecimal.ZERO, 0, returned);
        }
        boolean credited = gateway.credit(playerName, plan.total(), idempotencyKey);
        if (!credited) {
            return Outcome.fail(returned);
        }
        return new Outcome(true, plan.total(), plan.soldCount(), returned);
    }
}
