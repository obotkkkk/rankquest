package com.rankquest.api.module;

/**
 * Lifecycle hook cua module. Moi method co default rong nen module chi can override
 * phan no can.
 */
public interface ModuleLifecycle {

    ModuleLifecycle NO_OP = new ModuleLifecycle() {
    };

    /** Sau khi descriptor duoc chap nhan (dependencies hop le). */
    default void onRegistered(ModuleService modules) {
    }

    /** Server da san sang (world/economy da init). */
    default void onServerReady() {
    }

    /** Server sap tat - flush du lieu. */
    default void onServerStopping() {
    }
}
