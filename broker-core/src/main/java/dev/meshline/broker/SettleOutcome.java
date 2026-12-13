package dev.meshline.broker;

public enum SettleOutcome {
    ACKED,
    REQUEUED,
    DEAD_LETTERED,
    UNKNOWN_RECEIPT
}
