package dev.meshline.broker;

public record QueueStats(String name, int pending, int inflight, int dead, int maxDeliveries, String filter) {
}
