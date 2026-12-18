package com.rankquest.storage;

import com.rankquest.api.storage.StorageService;
import com.rankquest.db.DatabaseManager;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.Callable;

/** StorageService mac dinh: bao quanh DatabaseManager (SQLite) cua Core. */
public final class StorageManager implements StorageService {

    private final DatabaseManager db;

    public StorageManager(DatabaseManager db) {
        this.db = db;
    }

    @Override
    public int schemaVersion() {
        try {
            return db.version();
        } catch (SQLException e) {
            return -1;
        }
    }

    @Override
    public Path dataFile() {
        return db.file();
    }

    @Override
    public <T> T transaction(Callable<T> work) throws Exception {
        return db.inTransaction(work);
    }

    @Override
    public void async(String taskName, Runnable work) {
        db.async(taskName == null ? "storage" : taskName, work);
    }

    @Override
    public void registerModuleMigrations(String moduleId, List<String[]> migrations) {
        db.registerModuleMigrations(moduleId, migrations);
    }

    @Override
    public Connection connection() {
        return db.connection();
    }

    @Override
    public boolean isReady() {
        return db.isReady();
    }
}
