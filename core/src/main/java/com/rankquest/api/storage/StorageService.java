package com.rankquest.api.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Truy cap luu tru tap trung (SQLite hien tai). Module khong tu mo DB rieng.
 */
public interface StorageService {

    int schemaVersion();

    Path dataFile();

    /** Chay trong mot transaction DB (tu thread DB hoac test). */
    <T> T transaction(Callable<T> work) throws Exception;

    /** Chay tac vu ghi bat dong bo tren thread DB. */
    void async(String taskName, Runnable work);

    /** Dang ky migration additive cho module (versioned, idempotent). */
    void registerModuleMigrations(String moduleId, List<String[]> migrations);

    /**
     * Connection dung chung - CHI duoc dung tren thread DB (trong {@link #transaction}
     * hoac {@link #async}). Core se log canh bao neu goi sync tren server thread.
     */
    Connection connection();

    boolean isReady();
}
