package com.rankquest.api.economy;

import com.rankquest.util.NameKey;

import java.util.Locale;
import java.util.Objects;

/**
 * Tham chieu toi mot tai khoan tien te. Dung chung cho economy, transaction va tax.
 *
 * <pre>{@code
 * AccountRef.playerWallet("Jok")
 * AccountRef.serverTreasury()
 * AccountRef.taxTreasury()
 * AccountRef.bankAccount("Jok")
 * AccountRef.system("event-pool")
 * }</pre>
 */
public record AccountRef(AccountType type, String id) {

    public AccountRef {
        Objects.requireNonNull(type, "account type");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("account id khong duoc rong");
        }
    }

    public static AccountRef playerWallet(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("ten nguoi choi khong hop le");
        }
        return new AccountRef(AccountType.PLAYER_WALLET, key);
    }

    public static AccountRef bankAccount(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("ten nguoi choi khong hop le");
        }
        return new AccountRef(AccountType.BANK_ACCOUNT, "bank:" + key);
    }

    public static AccountRef serverTreasury() {
        return new AccountRef(AccountType.SERVER_TREASURY, "server-bank");
    }

    public static AccountRef taxTreasury() {
        return new AccountRef(AccountType.TAX_TREASURY, "tax-treasury");
    }

    public static AccountRef system(String id) {
        return new AccountRef(AccountType.SYSTEM_ACCOUNT, id);
    }

    public boolean isPlayerWallet() {
        return type == AccountType.PLAYER_WALLET;
    }

    /** Khoa duy nhat de ghi log/lich su, vd "player_wallet:jok". */
    public String key() {
        return type.name().toLowerCase(Locale.ROOT) + ":" + id;
    }

    /** Chu so huu (chi co y nghia voi tai khoan cua nguoi choi). */
    public String ownerName() {
        return isPlayerWallet() || type == AccountType.BANK_ACCOUNT ? id.replace("bank:", "") : "";
    }
}
