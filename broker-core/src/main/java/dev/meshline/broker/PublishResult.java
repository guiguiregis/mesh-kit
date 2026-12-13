package dev.meshline.broker;

public record PublishResult(MessageId id, int deliveredTo, boolean duplicate) {
}
