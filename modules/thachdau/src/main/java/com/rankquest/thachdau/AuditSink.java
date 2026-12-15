package com.rankquest.thachdau;

/** Ghi audit log cua core (adapter DatabaseManager.audit). */
@FunctionalInterface
public interface AuditSink {

    void record(String actor, String action, String target, String detail, String result);

    AuditSink NOOP = (actor, action, target, detail, result) -> {
    };
}
