package com.rankquest.taixiu;

@FunctionalInterface
public interface PointLedger {

    boolean addDirect(String playerName, int amount, String reason,
                      String idempotencyKey, String actor) throws Exception;
}
