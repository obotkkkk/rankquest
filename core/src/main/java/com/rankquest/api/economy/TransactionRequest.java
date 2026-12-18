package com.rankquest.api.economy;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Yeu cau giao dich gui toi TransactionService.
 *
 * <p>{@code source == null} nghia la he thong "in" tien (vd. ban do cho shop);
 * {@code target == null} nghia la he thong "huy" tien (vd. phi, rut).</p>
 */
public final class TransactionRequest {

    private final String transactionId;
    private final AccountRef source;
    private final AccountRef target;
    private final BigDecimal amount;
    private final String type;
    private final String taxCategory;
    private final String taxSideOverride;
    private final int quantity;
    private final String reason;
    private final String idempotencyKey;
    private final String actor;
    private final Map<String, String> metadata;

    private TransactionRequest(Builder b) {
        this.transactionId = b.transactionId == null || b.transactionId.isBlank()
                ? "tx-" + UUID.randomUUID() : b.transactionId;
        this.source = b.source;
        this.target = b.target;
        this.amount = b.amount;
        this.type = TransactionType.normalize(b.type);
        this.taxCategory = b.taxCategory;
        this.taxSideOverride = b.taxSideOverride;
        this.quantity = b.quantity;
        this.reason = b.reason;
        this.idempotencyKey = b.idempotencyKey;
        this.actor = b.actor;
        this.metadata = Map.copyOf(b.metadata);
    }

    public static Builder builder() {
        return new Builder();
    }

    public String transactionId() {
        return transactionId;
    }

    public AccountRef source() {
        return source;
    }

    public AccountRef target() {
        return target;
    }

    public BigDecimal amount() {
        return amount;
    }

    public String type() {
        return type;
    }

    public String taxCategory() {
        return taxCategory;
    }

    public String taxSideOverride() {
        return taxSideOverride;
    }

    public int quantity() {
        return quantity;
    }

    public String reason() {
        return reason;
    }

    public String idempotencyKey() {
        return idempotencyKey;
    }

    public String actor() {
        return actor;
    }

    public Map<String, String> metadata() {
        return metadata;
    }

    public boolean systemMint() {
        return source == null;
    }

    public boolean systemBurn() {
        return target == null;
    }

    public static final class Builder {
        private String transactionId;
        private AccountRef source;
        private AccountRef target;
        private BigDecimal amount = BigDecimal.ZERO;
        private String type = TransactionType.CUSTOM;
        private String taxCategory;
        private String taxSideOverride;
        private int quantity = 1;
        private String reason = "";
        private String idempotencyKey;
        private String actor = "system";
        private final Map<String, String> metadata = new LinkedHashMap<>();

        public Builder transactionId(String id) {
            this.transactionId = id;
            return this;
        }

        public Builder from(AccountRef account) {
            this.source = account;
            return this;
        }

        public Builder to(AccountRef account) {
            this.target = account;
            return this;
        }

        public Builder amount(BigDecimal value) {
            this.amount = value;
            return this;
        }

        public Builder amount(String value) {
            this.amount = value == null || value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value.trim());
            return this;
        }

        public Builder amount(double value) {
            this.amount = BigDecimal.valueOf(value);
            return this;
        }

        public Builder type(String value) {
            this.type = value;
            return this;
        }

        public Builder taxCategory(String value) {
            this.taxCategory = value;
            return this;
        }

        public Builder taxSide(String side) {
            this.taxSideOverride = side;
            return this;
        }

        public Builder quantity(int value) {
            this.quantity = Math.max(1, value);
            return this;
        }

        public Builder reason(String value) {
            this.reason = value == null ? "" : value;
            return this;
        }

        public Builder idempotencyKey(String value) {
            this.idempotencyKey = value;
            return this;
        }

        public Builder actor(String value) {
            this.actor = value;
            return this;
        }

        public Builder meta(String key, String value) {
            if (key != null && !key.isBlank() && value != null) {
                metadata.put(key, value);
            }
            return this;
        }

        public TransactionRequest build() {
            Objects.requireNonNull(amount, "amount");
            if (source == null && target == null) {
                throw new IllegalArgumentException("giao dich phai co it nhat mot ben nhan hoac gui");
            }
            if (source != null && target != null && source.key().equals(target.key())) {
                throw new IllegalArgumentException("tai khoan gui va nhan khong duoc trung nhau");
            }
            return new TransactionRequest(this);
        }
    }
}
