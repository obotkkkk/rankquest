package com.rankquest.auctionhouse;

import java.util.List;

/** Schema theo spec X: 6 bang + index. Tuong thich SQLite qua DatabaseManager cua Core. */
public final class AhMigrations {
    private AhMigrations() {}

    public static final String MODULE_ID = "auctionhouse";

    public static List<String[]> all() {
        String[] v1 = new String[] {
                """
                CREATE TABLE IF NOT EXISTS auction_listings (
                    listing_id TEXT PRIMARY KEY,
                    seller_uuid TEXT NOT NULL,
                    seller_name TEXT NOT NULL COLLATE NOCASE,
                    price_decimal TEXT NOT NULL,
                    item_nbt TEXT NOT NULL,
                    item_id TEXT NOT NULL DEFAULT '',
                    item_label TEXT NOT NULL DEFAULT '',
                    quantity INTEGER NOT NULL DEFAULT 1,
                    status TEXT NOT NULL DEFAULT 'open',
                    buyer_uuid TEXT,
                    buyer_name TEXT COLLATE NOCASE,
                    fee_decimal TEXT NOT NULL DEFAULT '0',
                    tax_decimal TEXT NOT NULL DEFAULT '0',
                    net_decimal TEXT NOT NULL DEFAULT '0',
                    transaction_id TEXT,
                    created_at INTEGER NOT NULL,
                    expires_at INTEGER NOT NULL,
                    closed_at INTEGER,
                    updated_at INTEGER NOT NULL
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_ah_listings_status ON auction_listings(status, expires_at)",
                "CREATE INDEX IF NOT EXISTS idx_ah_listings_seller ON auction_listings(seller_uuid, status)",
                "CREATE INDEX IF NOT EXISTS idx_ah_listings_label ON auction_listings(item_label)",
                """
                CREATE TABLE IF NOT EXISTS auction_transactions (
                    tx_row_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    transaction_id TEXT,
                    listing_id TEXT NOT NULL,
                    seller_uuid TEXT NOT NULL,
                    seller_name TEXT NOT NULL COLLATE NOCASE,
                    buyer_uuid TEXT NOT NULL,
                    buyer_name TEXT NOT NULL COLLATE NOCASE,
                    item_id TEXT NOT NULL DEFAULT '',
                    item_label TEXT NOT NULL DEFAULT '',
                    quantity INTEGER NOT NULL DEFAULT 1,
                    price_decimal TEXT NOT NULL,
                    fee_decimal TEXT NOT NULL DEFAULT '0',
                    tax_decimal TEXT NOT NULL DEFAULT '0',
                    net_decimal TEXT NOT NULL DEFAULT '0',
                    status TEXT NOT NULL,
                    created_at INTEGER NOT NULL
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_ah_tx_buyer ON auction_transactions(buyer_uuid, created_at)",
                "CREATE INDEX IF NOT EXISTS idx_ah_tx_seller ON auction_transactions(seller_uuid, created_at)",
                "CREATE INDEX IF NOT EXISTS idx_ah_tx_listing ON auction_transactions(listing_id)",
                """
                CREATE TABLE IF NOT EXISTS auction_pending_items (
                    pending_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    owner_uuid TEXT NOT NULL,
                    owner_name TEXT NOT NULL COLLATE NOCASE,
                    listing_id TEXT NOT NULL,
                    item_nbt TEXT NOT NULL,
                    item_label TEXT NOT NULL DEFAULT '',
                    quantity INTEGER NOT NULL DEFAULT 1,
                    reason TEXT NOT NULL DEFAULT 'unknown',
                    status TEXT NOT NULL DEFAULT 'pending',
                    claim_key TEXT UNIQUE,
                    created_at INTEGER NOT NULL,
                    delivered_at INTEGER
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_ah_pending_owner ON auction_pending_items(owner_uuid, status)",
                """
                CREATE TABLE IF NOT EXISTS auction_pending_payments (
                    payout_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    seller_uuid TEXT NOT NULL,
                    seller_name TEXT NOT NULL COLLATE NOCASE,
                    amount_decimal TEXT NOT NULL,
                    reason TEXT NOT NULL,
                    idempotency_key TEXT UNIQUE,
                    status TEXT NOT NULL DEFAULT 'pending',
                    created_at INTEGER NOT NULL,
                    paid_at INTEGER
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_ah_payout_owner ON auction_pending_payments(seller_uuid, status)",
                """
                CREATE TABLE IF NOT EXISTS auction_player_limits (
                    player_uuid TEXT PRIMARY KEY,
                    player_name TEXT NOT NULL COLLATE NOCASE,
                    extra_slots INTEGER NOT NULL DEFAULT 0,
                    banned_until INTEGER NOT NULL DEFAULT 0,
                    ban_reason TEXT,
                    updated_at INTEGER NOT NULL
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS auction_settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """
        };
        return List.<String[]>of(v1);
    }
}
