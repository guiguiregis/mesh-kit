package dev.meshline.cloud.domain;

public enum ActualState {
    PROVISIONING,
    RUNNING,
    DRAINING,
    DRAINED,
    DELETING,
    DEGRADED,
    FAILED,
    ABSENT
}
