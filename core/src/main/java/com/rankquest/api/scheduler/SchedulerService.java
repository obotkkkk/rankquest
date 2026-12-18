package com.rankquest.api.scheduler;

/**
 * Chay tac vu dung thread/ngu canh: server tick cho logic game, thread DB cho IO.
 */
public interface SchedulerService {

    /** Chay tren server thread (hoac ngay lap tuc neu server chua san sang). */
    void onServerThread(Runnable task);

    /** Chay sau N tick (20 tick = 1 giay). */
    void laterTicks(int ticks, Runnable task);

    /** Chay tren thread DB cua Core. */
    void onDbThread(String taskName, Runnable task);

    /** Chay tren thread DB roi quay ve server thread voi ket qua. */
    <T> void dbThenServer(String taskName, java.util.function.Supplier<T> work,
                          java.util.function.Consumer<T> callback);
}
