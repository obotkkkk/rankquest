package com.rankquest.thachdau;

/** Cong doi so du Point (adapter cua EconomyManager cua core). */
@FunctionalInterface
public interface PointGateway {

    /** Cong/tru Point, tra ve true khi giao dich da ghi thanh cong. */
    boolean add(String player, int amount, String reason, String idemKey, String actor);
}
