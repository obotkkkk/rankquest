package com.rankquest.event;

import com.rankquest.api.event.CoreEvent;
import com.rankquest.api.event.EventBus;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Event bus don gian, thread-safe, co chan de quy.
 *
 * <p>Listener chay dong bo tren thread phat event: phai nhanh, khong duoc nem exception
 * (Core bat va log), khong duoc goi nguoc gay vong lap event (Core chan sau
 * {@value #MAX_DEPTH} cap long nhau).</p>
 */
public final class SimpleEventBus implements EventBus {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");
    private static final int MAX_DEPTH = 8;

    private final Map<Class<?>, List<Consumer<?>>> listeners = new ConcurrentHashMap<>();
    private final ThreadLocal<Integer> depth = ThreadLocal.withInitial(() -> 0);

    @Override
    public <E extends CoreEvent> EventSubscription subscribe(Class<E> type, Consumer<E> listener) {
        if (type == null || listener == null) {
            throw new IllegalArgumentException("event type/listener khong duoc null");
        }
        listeners.computeIfAbsent(type, key -> new CopyOnWriteArrayList<>()).add(listener);
        return () -> unsubscribe(type, listener);
    }

    @Override
    public <E extends CoreEvent> void unsubscribe(Class<E> type, Consumer<E> listener) {
        if (type == null || listener == null) {
            return;
        }
        List<Consumer<?>> list = listeners.get(type);
        if (list != null) {
            list.remove(listener);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E extends CoreEvent> E post(E event) {
        if (event == null) {
            return null;
        }
        int current = depth.get();
        if (current >= MAX_DEPTH) {
            LOGGER.warn("[RankQuest] event '{}' long nhau qua {} cap - bo qua de chan vong lap",
                    event.eventName(), current);
            return event;
        }
        depth.set(current + 1);
        try {
            List<Consumer<?>> list = listeners.get(event.getClass());
            if (list == null || list.isEmpty()) {
                return event;
            }
            for (Consumer<?> listener : list) {
                try {
                    ((Consumer<E>) listener).accept(event);
                } catch (RuntimeException e) {
                    LOGGER.error("[RankQuest] listener loi o event '{}': {}",
                            event.eventName(), e.toString());
                }
            }
        } finally {
            depth.set(current);
        }
        return event;
    }

    @Override
    public int listenerCount(Class<? extends CoreEvent> type) {
        List<Consumer<?>> list = type == null ? null : listeners.get(type);
        return list == null ? 0 : list.size();
    }

    @Override
    public boolean isCancelled(CoreEvent event) {
        return event != null && event.cancelled();
    }

    /** Xoa toan bo listener (dung khi shutdown/test). */
    public void clear() {
        listeners.clear();
    }
}
