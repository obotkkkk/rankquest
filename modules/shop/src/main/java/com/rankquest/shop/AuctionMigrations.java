package com.rankquest.shop;

import java.util.List;

public final class AuctionMigrations {
    private AuctionMigrations() {}

    public static List<String[]> all() {
        String[] migration = new String[] {
                        """
                        CREATE TABLE IF NOT EXISTS auction_listing (
                            listing_id TEXT PRIMARY KEY,
                            seller_name TEXT NOT NULL COLLATE NOCASE,
                            price_decimal TEXT NOT NULL,
                            item_nbt TEXT NOT NULL,
                            status TEXT NOT NULL DEFAULT 'open',
                            created_uptime INTEGER NOT NULL,
                            expires_uptime INTEGER NOT NULL,
                            created_at INTEGER NOT NULL,
                            sold_at INTEGER,
                            buyer_name TEXT COLLATE NOCASE,
                            purchase_key TEXT UNIQUE,
                            updated_at INTEGER NOT NULL
                        )
                        """,
                        "CREATE INDEX IF NOT EXISTS idx_auction_listing_status ON auction_listing(status, expires_uptime)",
                        "CREATE INDEX IF NOT EXISTS idx_auction_listing_seller ON auction_listing(seller_name, status)",
                        """
                        CREATE TABLE IF NOT EXISTS auction_inbox (
                            inbox_id INTEGER PRIMARY KEY AUTOINCREMENT,
                            owner_name TEXT NOT NULL COLLATE NOCASE,
                            listing_id TEXT NOT NULL,
                            item_nbt TEXT NOT NULL,
                            status TEXT NOT NULL DEFAULT 'pending',
                            claim_key TEXT UNIQUE,
                            created_at INTEGER NOT NULL,
                            claimed_at INTEGER
                        )
                        """,
                        "CREATE INDEX IF NOT EXISTS idx_auction_inbox_owner ON auction_inbox(owner_name, status)",
                        "CREATE UNIQUE INDEX IF NOT EXISTS uq_auction_inbox_claim_key ON auction_inbox(claim_key)",
                        """
                        CREATE TABLE IF NOT EXISTS auction_claim (
                            claim_key TEXT PRIMARY KEY,
                            listing_id TEXT NOT NULL,
                            buyer_name TEXT NOT NULL COLLATE NOCASE,
                            seller_name TEXT NOT NULL COLLATE NOCASE,
                            price_decimal TEXT NOT NULL,
                            tax_decimal TEXT NOT NULL,
                            net_decimal TEXT NOT NULL,
                            result TEXT NOT NULL,
                            created_at INTEGER NOT NULL
                        )
                        """,
                        """
                        CREATE TABLE IF NOT EXISTS auction_clock (
                            id INTEGER PRIMARY KEY CHECK (id=1),
                            uptime_seconds INTEGER NOT NULL
                        )
                        """,
                        "INSERT OR IGNORE INTO auction_clock(id,uptime_seconds) VALUES(1,0)"
        };
        java.util.ArrayList<String[]> result=new java.util.ArrayList<>();
        result.add(migration);
        return result;
    }
}
