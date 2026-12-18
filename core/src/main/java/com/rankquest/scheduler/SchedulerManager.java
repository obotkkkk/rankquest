package com.rankquest.scheduler;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.scheduler.SchedulerService;
import com.rankquest.db.DatabaseManager;

import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Thuc thi tac vu dung thread: server thread cho logic game, thread DB cho IO. */
public final class SchedulerManager implements SchedulerService {

    private record Delayed(long seq, int dueTick, Runnable task) {
    }

    private final DatabaseManager db;
    private final PriorityQueue<Delayed> delayed = new PriorityQueue<>(
            (a, b) -> a.dueTick != b.dueTick ? Integer.compare(a.dueTick, b.dueTick)
                    : Long.compare(a.seq, b.seq));
    private final AtomicLong seq = new AtomicLong();
    private volatile int currentTick;

    public SchedulerManager(DatabaseManager db) {
        this.db = db;
    }

    @Override
    public void onServerThread(Runnable task) {
        if (task == null) {
            return;
        }
        var server = RankQuestAPI.server();
        if (server != null) {
            server.execute(task);
        } else {
            task.run();
        }
    }

    @Override
    public void laterTicks(int ticks, Runnable task) {
        if (task == null) {
            return;
        }
        if (ticks <= 0) {
            onServerThread(task);
            return;
        }
        synchronized (delayed) {
            delayed.add(new Delayed(seq.incrementAndGet(), currentTick + ticks, task));
        }
    }

    @Override
    public void onDbThread(String taskName, Runnable task) {
        if (task == null) {
            return;
        }
        db.async(taskName == null ? "scheduler" : taskName, task);
    }

    @Override
    public <T> void dbThenServer(String taskName, Supplier<T> work, Consumer<T> callback) {
        if (work == null) {
            return;
        }
        db.async(taskName == null ? "scheduler" : taskName, () -> {
            T value;
            try {
                value = work.get();
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger("RankQuest")
                        .error("[RankQuest] scheduler '{}' loi: {}", taskName, e.toString());
                return;
            }
            if (callback != null) {
                onServerThread(() -> callback.accept(value));
            }
        });
    }

    /** Goi moi tick tu Core de chay cac tac vu hen gio. */
    public void tick(int serverTick) {
        currentTick = serverTick;
        while (true) {
            Delayed next;
            synchronized (delayed) {
                next = delayed.peek();
                if (next == null || next.dueTick > serverTick) {
                    return;
                }
                delayed.poll();
            }
            try {
                next.task.run();
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger("RankQuest")
                        .error("[RankQuest] tac vu hen gio loi: {}", e.toString());
            }
        }
    }

    public int pendingDelayed() {
        synchronized (delayed) {
            return delayed.size();
        }
    }
}
