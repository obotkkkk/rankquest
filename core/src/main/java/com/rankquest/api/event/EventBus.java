package com.rankquest.api.event;

import java.util.function.Consumer;

/**
 * Event bus tap trung cua Core.
 *
 * <p>Module dang ky lang nghe bang {@link #subscribe(Class, Consumer)} va co the huy
 * dang ky bang {@link EventSubscription#unsubscribe()} (hoac
 * {@link #unsubscribe(Class, Consumer)}).</p>
 *
 * <p>Quy uoc: listener phai nhanh va khong duoc nem exception (Core bat va log).
 * Event pre-* duoc phep huy; Core kiem tra {@link #isCancelled(CoreEvent)}.</p>
 */
public interface EventBus {

    <E extends CoreEvent> EventSubscription subscribe(Class<E> type, Consumer<E> listener);

    <E extends CoreEvent> void unsubscribe(Class<E> type, Consumer<E> listener);

    /** Phat event dong bo cho tat ca listener; tra ve chinh event de kiem tra cancelled. */
    <E extends CoreEvent> E post(E event);

    int listenerCount(Class<? extends CoreEvent> type);

    boolean isCancelled(CoreEvent event);

    @FunctionalInterface
    interface EventSubscription {
        void unsubscribe();
    }
}
