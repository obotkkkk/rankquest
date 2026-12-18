package com.rankquest.economy;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.EconomyService;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionService;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxService;
import com.rankquest.db.DatabaseManager;
import com.rankquest.storage.AccountStore;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;

/**
 * EconomyService mac dinh cua Core: viet tren TransactionService nen moi thay doi
 * so du deu di qua mot duong ong duy nhat (co thue + lich su + idempotency).
 */
public final class DefaultEconomyService implements EconomyService {

    private final DatabaseManager db;
    private final AccountStore accounts;
    private final TransactionService transactions;
    private final TaxService taxes;

    public DefaultEconomyService(DatabaseManager db, AccountStore accounts,
                                 TransactionService transactions, TaxService taxes) {
        this.db = db;
        this.accounts = accounts;
        this.transactions = transactions;
        this.taxes = taxes;
    }

    @Override
    public BigDecimal getBalance(AccountRef account) {
        if (account == null) {
            return BigDecimal.ZERO;
        }
        try {
            return db.sync(() -> accounts.read(db.connection(), account));
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    @Override
    public void getBalanceAsync(AccountRef account, Consumer<BigDecimal> callback) {
        if (callback == null) {
            return;
        }
        if (account == null || !db.isReady()) {
            callback.accept(BigDecimal.ZERO);
            return;
        }
        db.async("core.economy.balance", () -> {
            BigDecimal value = BigDecimal.ZERO;
            try {
                value = accounts.read(db.connection(), account);
            } catch (Exception e) {
                value = BigDecimal.ZERO;
            }
            BigDecimal finalValue = value;
            var server = com.rankquest.api.RankQuestAPI.server();
            if (server != null) {
                server.execute(() -> callback.accept(finalValue));
            } else {
                callback.accept(finalValue);
            }
        });
    }

    @Override
    public TransactionResult deposit(AccountRef account, BigDecimal amount, String reason,
                                     String idempotencyKey, String actor) {
        if (account == null) {
            return TransactionResult.fail("tx-none", amount, "Tài khoản không hợp lệ");
        }
        return executeTransaction(TransactionRequest.builder()
                .to(account)
                .amount(amount)
                .type(TransactionType.DEPOSIT)
                .taxCategory(TaxCategory.NONE)
                .reason(reason)
                .idempotencyKey(idempotencyKey)
                .actor(actor)
                .build());
    }

    @Override
    public TransactionResult withdraw(AccountRef account, BigDecimal amount, String reason,
                                      String idempotencyKey, String actor) {
        if (account == null) {
            return TransactionResult.fail("tx-none", amount, "Tài khoản không hợp lệ");
        }
        return executeTransaction(TransactionRequest.builder()
                .from(account)
                .amount(amount)
                .type(TransactionType.WITHDRAW)
                .taxCategory(TaxCategory.NONE)
                .reason(reason)
                .idempotencyKey(idempotencyKey)
                .actor(actor)
                .build());
    }

    @Override
    public TransactionResult transfer(AccountRef from, AccountRef to, BigDecimal amount, String reason,
                                      String idempotencyKey, String actor) {
        return executeTransaction(TransactionRequest.builder()
                .from(from)
                .to(to)
                .amount(amount)
                .type(TransactionType.TRANSFER)
                .taxCategory(TaxCategory.TRANSFER)
                .reason(reason)
                .idempotencyKey(idempotencyKey)
                .actor(actor)
                .build());
    }

    @Override
    public TransactionResult executeTransaction(TransactionRequest request) {
        return transactions.execute(request);
    }

    @Override
    public TransactionService transactionService() {
        return transactions;
    }

    @Override
    public TaxService taxService() {
        return taxes;
    }

    @Override
    public Currency currency() {
        return taxes.currency();
    }

    @Override
    public List<TransactionService.TransactionRecord> history(AccountRef account, int limit) {
        return transactions.history(account, limit);
    }
}
