package com.rankquest.thachdau;

import java.util.List;

/** Migration cua module thach dau (additive, idempotent, khong dung PRAGMA user_version). */
public final class ThachDauMigrations {

    private ThachDauMigrations() {
    }

    public static List<String[]> all() {
        return List.<String[]>of(new String[]{
                """
                CREATE TABLE IF NOT EXISTS thachdau_duels (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    challenger TEXT NOT NULL COLLATE NOCASE,
                    challenged TEXT NOT NULL COLLATE NOCASE,
                    amount INTEGER NOT NULL CHECK (amount > 0),
                    fee INTEGER NOT NULL DEFAULT 0 CHECK (fee >= 0),
                    prize INTEGER NOT NULL DEFAULT 0 CHECK (prize >= 0),
                    state TEXT NOT NULL CHECK (
                        state IN ('STAKING', 'ACTIVE', 'FINISHED', 'DRAW', 'CANCELLED')
                    ),
                    stake_a INTEGER NOT NULL DEFAULT 0 CHECK (stake_a >= 0),
                    stake_b INTEGER NOT NULL DEFAULT 0 CHECK (stake_b >= 0),
                    prize_paid INTEGER NOT NULL DEFAULT 0 CHECK (prize_paid >= 0),
                    refund_a INTEGER NOT NULL DEFAULT 0 CHECK (refund_a >= 0),
                    refund_b INTEGER NOT NULL DEFAULT 0 CHECK (refund_b >= 0),
                    winner TEXT COLLATE NOCASE,
                    loser TEXT COLLATE NOCASE,
                    reason TEXT,
                    crash_count INTEGER NOT NULL DEFAULT 0 CHECK (crash_count >= 0),
                    created_at INTEGER NOT NULL,
                    accepted_at INTEGER,
                    ends_at INTEGER,
                    finished_at INTEGER
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_thachdau_duels_state ON thachdau_duels(state)",
                "CREATE INDEX IF NOT EXISTS idx_thachdau_duels_challenger ON thachdau_duels(challenger)",
                "CREATE INDEX IF NOT EXISTS idx_thachdau_duels_challenged ON thachdau_duels(challenged)",
                "CREATE INDEX IF NOT EXISTS idx_thachdau_duels_state_prize ON thachdau_duels(state, prize_paid)",
                """
                CREATE TABLE IF NOT EXISTS thachdau_settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """
        });
    }
}
