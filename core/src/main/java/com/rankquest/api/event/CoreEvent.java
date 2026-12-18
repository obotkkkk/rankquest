package com.rankquest.api.event;

/**
 * Moc danh dau mot event cua Core. Module co the lang nghe bat ky event nao
 * implement interface nay ma khong can sua Core.
 */
public interface CoreEvent {

    /** Ten ngan gon cua event (dung cho log/chan doan). */
    default String eventName() {
        return getClass().getSimpleName();
    }

    /** Event co the bi huy boi listener (pre-event) hay khong. */
    default boolean cancellable() {
        return false;
    }

    /** True neu event da bi mot listener huy. */
    default boolean cancelled() {
        return false;
    }
}
