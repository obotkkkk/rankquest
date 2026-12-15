package com.rankquest.thachdau;

/** Ben cuoc trong mot tran: A = nguoi thach dau, B = nguoi duoc thach. */
public enum DuelSide {
    A,
    B;

    public String key() {
        return this == A ? "a" : "b";
    }
}
