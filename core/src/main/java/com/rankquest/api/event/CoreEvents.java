package com.rankquest.api.event;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxResult;

import java.math.BigDecimal;

/**
 * Tap hop event cua Core. Moi event la mot class/record rieng de module dang ky
 * theo type an toan:
 *
 * <pre>{@code
 * RankQuestAPI.events().subscribe(CoreEvents.TransactionCompletedEvent.class, event -> {
 *     // ...
 * });
 * }</pre>
 */
public final class CoreEvents {

    private CoreEvents() {
    }

    // ===================== Kinh te =====================

    /** Pre-event, co the huy giao dich (vi du vi pham chinh sach). */
    public static final class BeforeTransactionEvent implements CoreEvent {
        private final TransactionRequest request;
        private boolean cancelled;
        private String reason;

        public BeforeTransactionEvent(TransactionRequest request) {
            this.request = request;
        }

        public TransactionRequest request() {
            return request;
        }

        public void cancel(String why) {
            this.cancelled = true;
            this.reason = why;
        }

        @Override
        public boolean cancellable() {
            return true;
        }

        @Override
        public boolean cancelled() {
            return cancelled;
        }

        public String reason() {
            return reason;
        }
    }

    public record TransactionCompletedEvent(String transactionId,
                                            String type,
                                            String taxCategory,
                                            AccountRef source,
                                            AccountRef target,
                                            BigDecimal amount,
                                            BigDecimal taxAmount,
                                            long createdAt) implements CoreEvent {
    }

    public record TransactionFailedEvent(TransactionRequest request, String error) implements CoreEvent {
    }

    public record BalanceChangedEvent(String accountKey,
                                      BigDecimal before,
                                      BigDecimal after,
                                      String reason,
                                      String transactionId) implements CoreEvent {
    }

    // ===================== Thue =====================

    /** Pre-event: listener co the huy tinh thue (tax = 0). */
    public static final class BeforeTaxCalculationEvent implements CoreEvent {
        private final TaxContext context;
        private boolean cancelled;
        private String reason;

        public BeforeTaxCalculationEvent(TaxContext context) {
            this.context = context;
        }

        public TaxContext context() {
            return context;
        }

        public void cancel(String why) {
            this.cancelled = true;
            this.reason = why;
        }

        @Override
        public boolean cancellable() {
            return true;
        }

        @Override
        public boolean cancelled() {
            return cancelled;
        }

        public String reason() {
            return reason;
        }
    }

    public record TaxCalculatedEvent(TaxContext context, TaxResult result) implements CoreEvent {
    }

    public record TaxRateChangedEvent(String category, TaxPolicy before, TaxPolicy after,
                                      String actor) implements CoreEvent {
    }

    public record TaxCollectedEvent(String category, BigDecimal baseAmount, BigDecimal taxAmount,
                                   String accountKey, String transactionId) implements CoreEvent {
    }

    public record TaxExemptedEvent(String category, String playerName, String reason) implements CoreEvent {
    }

    /**
     * Pet/Modifier da giam thue cho mot lan thu.
     *
     * @param playerName   nguoi duoc giam (co the null)
     * @param category     danh muc thue
     * @param originalTax  thue goc
     * @param finalTax     thue thuc nop
     * @param sources      modifier da dung (id)
     */
    public record TaxModifierAppliedEvent(String playerName, String category,
                                          BigDecimal originalTax, BigDecimal finalTax,
                                          java.util.List<String> sources) implements CoreEvent {
    }

    /** Thue thuc thu da duoc phan bo vao quy server / burn. */
    public record TaxRoutedEvent(String category, BigDecimal finalTax, BigDecimal serverBank,
                                 BigDecimal burn, String transactionId) implements CoreEvent {
    }

    /** Da thu thue thu nhap ca nhan dinh ky tren so du. */
    public record IncomeTaxAssessedEvent(String playerName, String collectionId,
                                         BigDecimal baseBalance, BigDecimal originalTax,
                                         BigDecimal finalTax, BigDecimal balanceAfter,
                                         long periodStart, long periodEnd) implements CoreEvent {
    }

    // ===================== Shop =====================

    public static final class BeforeShopPurchaseEvent implements CoreEvent {
        private final String playerName;
        private final String itemId;
        private final int quantity;
        private BigDecimal baseAmount;
        private BigDecimal taxAmount;
        private boolean cancelled;
        private String reason;

        public BeforeShopPurchaseEvent(String playerName, String itemId, int quantity,
                                       BigDecimal baseAmount, BigDecimal taxAmount) {
            this.playerName = playerName;
            this.itemId = itemId;
            this.quantity = quantity;
            this.baseAmount = baseAmount;
            this.taxAmount = taxAmount;
        }

        public String playerName() {
            return playerName;
        }

        public String itemId() {
            return itemId;
        }

        public int quantity() {
            return quantity;
        }

        public BigDecimal baseAmount() {
            return baseAmount;
        }

        public BigDecimal taxAmount() {
            return taxAmount;
        }

        public BigDecimal totalAmount() {
            return baseAmount.add(taxAmount);
        }

        public void cancel(String why) {
            this.cancelled = true;
            this.reason = why;
        }

        @Override
        public boolean cancellable() {
            return true;
        }

        @Override
        public boolean cancelled() {
            return cancelled;
        }

        public String reason() {
            return reason;
        }
    }

    public record ShopPurchaseEvent(String playerName, String itemId, int quantity,
                                    BigDecimal baseAmount, BigDecimal taxAmount,
                                    String transactionId) implements CoreEvent {
    }

    public static final class BeforeShopSellEvent implements CoreEvent {
        private final String playerName;
        private final String itemId;
        private final int quantity;
        private BigDecimal baseAmount;
        private BigDecimal taxAmount;
        private boolean cancelled;
        private String reason;

        public BeforeShopSellEvent(String playerName, String itemId, int quantity,
                                   BigDecimal baseAmount, BigDecimal taxAmount) {
            this.playerName = playerName;
            this.itemId = itemId;
            this.quantity = quantity;
            this.baseAmount = baseAmount;
            this.taxAmount = taxAmount;
        }

        public String playerName() {
            return playerName;
        }

        public String itemId() {
            return itemId;
        }

        public int quantity() {
            return quantity;
        }

        public BigDecimal baseAmount() {
            return baseAmount;
        }

        public BigDecimal taxAmount() {
            return taxAmount;
        }

        public BigDecimal netAmount() {
            return baseAmount.subtract(taxAmount);
        }

        public void cancel(String why) {
            this.cancelled = true;
            this.reason = why;
        }

        @Override
        public boolean cancellable() {
            return true;
        }

        @Override
        public boolean cancelled() {
            return cancelled;
        }

        public String reason() {
            return reason;
        }
    }

    public record ShopSellEvent(String playerName, String itemId, int quantity,
                                BigDecimal baseAmount, BigDecimal taxAmount,
                                String transactionId) implements CoreEvent {
    }

    // ===================== Pet (chuan bi cho module tuong lai) =====================

    public record PetCreatedEvent(String petId, String ownerUuid, String ownerName, String petType,
                                  String rarity) implements CoreEvent {
    }

    public record PetRemovedEvent(String petId, String ownerUuid, String petType) implements CoreEvent {
    }

    public record PetLevelUpEvent(String petId, String ownerUuid, String petType, int fromLevel,
                                  int toLevel) implements CoreEvent {
    }

    public record PetActivatedEvent(String petId, String ownerUuid, String previousPetId) implements CoreEvent {
    }

    public record PetAbilityTriggeredEvent(String petId, String ownerUuid, String abilityId,
                                           String trigger) implements CoreEvent {
    }

    // ===================== Module =====================

    public record ModuleRegisteredEvent(String moduleId, String version, int apiVersion,
                                        boolean ready) implements CoreEvent {
    }
}
