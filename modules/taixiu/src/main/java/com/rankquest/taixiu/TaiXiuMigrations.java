package com.rankquest.taixiu;

import java.util.List;

public final class TaiXiuMigrations {

    private TaiXiuMigrations() {
    }

    public static List<String[]> all() {
        return List.<String[]>of(new String[]{
                """
                CREATE TABLE IF NOT EXISTS taixiu_sessions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    state TEXT NOT NULL CHECK (state IN ('OPEN', 'LOCKED', 'RESULTED', 'SETTLED', 'VOID')),
                    seed TEXT NOT NULL,
                    seed_hash TEXT NOT NULL,
                    seed_revealed TEXT,
                    dice1 INTEGER CHECK (dice1 IS NULL OR dice1 BETWEEN 1 AND 6),
                    dice2 INTEGER CHECK (dice2 IS NULL OR dice2 BETWEEN 1 AND 6),
                    dice3 INTEGER CHECK (dice3 IS NULL OR dice3 BETWEEN 1 AND 6),
                    total INTEGER CHECK (total IS NULL OR total BETWEEN 3 AND 18),
                    result TEXT CHECK (result IS NULL OR result IN ('TAI', 'XIU', 'SPECIAL')),
                    admin_override INTEGER NOT NULL DEFAULT 0 CHECK (admin_override IN (0, 1)),
                    created_at INTEGER NOT NULL,
                    closes_at INTEGER NOT NULL,
                    lock_at INTEGER NOT NULL,
                    resulted_at INTEGER,
                    settled_at INTEGER
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS taixiu_bets (
                    session_id INTEGER NOT NULL REFERENCES taixiu_sessions(id),
                    player_name TEXT NOT NULL COLLATE NOCASE,
                    side TEXT NOT NULL CHECK (side IN ('TAI', 'XIU')),
                    amount INTEGER NOT NULL CHECK (amount > 0),
                    status TEXT NOT NULL CHECK (
                        status IN ('PENDING', 'ACTIVE', 'WON', 'LOST', 'PAID', 'REFUNDED')
                    ),
                    payout INTEGER NOT NULL DEFAULT 0 CHECK (payout >= 0),
                    tax INTEGER NOT NULL DEFAULT 0 CHECK (tax >= 0),
                    created_at INTEGER NOT NULL,
                    PRIMARY KEY (session_id, player_name)
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS taixiu_bank (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    balance INTEGER NOT NULL
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS taixiu_bank_log (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    delta INTEGER NOT NULL,
                    balance_after INTEGER NOT NULL,
                    reason TEXT NOT NULL,
                    ref TEXT,
                    actor TEXT NOT NULL,
                    created_at INTEGER NOT NULL
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS taixiu_settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS taixiu_outbox (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    event_id TEXT NOT NULL UNIQUE,
                    type TEXT NOT NULL,
                    session_id INTEGER REFERENCES taixiu_sessions(id),
                    payload TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
                    next_attempt_at INTEGER NOT NULL,
                    status TEXT NOT NULL CHECK (status IN ('PENDING', 'SENT', 'DEAD')),
                    last_error TEXT,
                    sent_at INTEGER
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_taixiu_sessions_state_closes "
                        + "ON taixiu_sessions(state, closes_at)",
                "CREATE INDEX IF NOT EXISTS idx_taixiu_bets_session_status "
                        + "ON taixiu_bets(session_id, status)",
                "CREATE INDEX IF NOT EXISTS idx_taixiu_outbox_status_next "
                        + "ON taixiu_outbox(status, next_attempt_at, id)",
                "CREATE INDEX IF NOT EXISTS idx_taixiu_bank_log_created "
                        + "ON taixiu_bank_log(created_at, id)"
        });
    }
}
