package com.rankquest.taixiu;

@FunctionalInterface
public interface DatabaseDispatcher {

    void async(String taskName, Runnable task);
}
