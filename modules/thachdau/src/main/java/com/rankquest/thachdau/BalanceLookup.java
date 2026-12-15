package com.rankquest.thachdau;

/** Doc so du Point (adapter cua EconomyManager, chay tren thread DB). */
@FunctionalInterface
public interface BalanceLookup {

    int balance(String player);
}
