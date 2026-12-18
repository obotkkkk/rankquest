package com.rankquest.api.economy;

/** Loai tai khoan ma Core quan ly. Module moi chi duoc dung qua AccountRef. */
public enum AccountType {
    /** Vi nguoi choi (points_balance, API kinh te cu). */
    PLAYER_WALLET,
    /** Tai khoan ngan hang cua nguoi choi (core_accounts). */
    BANK_ACCOUNT,
    /** Quy may chu dung chung (server_bank). */
    SERVER_TREASURY,
    /** Quy thue (core_accounts). */
    TAX_TREASURY,
    /** Tai khoan he thong/khac do module dang ky (core_accounts). */
    SYSTEM_ACCOUNT
}
