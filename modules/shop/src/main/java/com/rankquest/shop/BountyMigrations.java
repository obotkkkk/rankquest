package com.rankquest.shop;

import java.util.List;

public final class BountyMigrations {
    private BountyMigrations() {}

    public static List<String[]> all() {
        return List.<String[]>of(new String[]{
                """
                CREATE TABLE IF NOT EXISTS kill_bounty_clock (
                    id INTEGER PRIMARY KEY CHECK (id=1),
                    uptime_seconds INTEGER NOT NULL
                )
                """,
                "INSERT OR IGNORE INTO kill_bounty_clock(id,uptime_seconds) VALUES(1,0)",
                """
                CREATE TABLE IF NOT EXISTS kill_bounties (
                    bounty_id TEXT PRIMARY KEY,
                    creator_name TEXT NOT NULL COLLATE NOCASE,
                    target_name TEXT NOT NULL COLLATE NOCASE,
                    reward_decimal TEXT NOT NULL,
                    status TEXT NOT NULL DEFAULT 'open',
                    created_uptime INTEGER NOT NULL,
                    expires_uptime INTEGER NOT NULL,
                    accepted_by TEXT COLLATE NOCASE,
                    killer_name TEXT COLLATE NOCASE,
                    completed_at INTEGER,
                    cancelled_at INTEGER,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_kill_bounty_status ON kill_bounties(status, expires_uptime)",
                "CREATE INDEX IF NOT EXISTS idx_kill_bounty_target ON kill_bounties(target_name, status)",
                "CREATE INDEX IF NOT EXISTS idx_kill_bounty_creator ON kill_bounties(creator_name, status)",
                """
                CREATE TABLE IF NOT EXISTS kill_bounty_escrow (
                    bounty_id TEXT PRIMARY KEY,
                    amount_decimal TEXT NOT NULL,
                    status TEXT NOT NULL DEFAULT 'held',
                    held_at INTEGER NOT NULL,
                    released_at INTEGER
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS kill_bounty_acceptances (
                    bounty_id TEXT NOT NULL,
                    player_name TEXT NOT NULL COLLATE NOCASE,
                    status TEXT NOT NULL DEFAULT 'active',
                    accepted_at INTEGER NOT NULL,
                    completed_at INTEGER,
                    PRIMARY KEY (bounty_id, player_name)
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_kill_bounty_accept_player ON kill_bounty_acceptances(player_name, status)",
                """
                CREATE TABLE IF NOT EXISTS kill_bounty_claim (
                    claim_key TEXT PRIMARY KEY,
                    bounty_id TEXT NOT NULL,
                    killer_name TEXT NOT NULL COLLATE NOCASE,
                    creator_name TEXT NOT NULL COLLATE NOCASE,
                    target_name TEXT NOT NULL COLLATE NOCASE,
                    reward_decimal TEXT NOT NULL,
                    tax_decimal TEXT NOT NULL,
                    net_decimal TEXT NOT NULL,
                    result TEXT NOT NULL,
                    created_at INTEGER NOT NULL
                )
                """,
                "CREATE UNIQUE INDEX IF NOT EXISTS uq_kill_bounty_claim_killer ON kill_bounty_claim(bounty_id)"
        });
    }
}
