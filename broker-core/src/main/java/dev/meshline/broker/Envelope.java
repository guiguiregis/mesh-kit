package dev.meshline.broker;

import java.time.Instant;

public record Envelope(MessageId id, TopicName topic, String payload, Instant publishedAt) {
    public Envelope {
        if (id == null) {
            throw new IllegalArgumentException("message id is required");
        }
        if (topic == null) {
            throw new IllegalArgumentException("topic is required");
        }
        if (payload == null) {
            throw new IllegalArgumentException("payload is required");
        }
        if (publishedAt == null) {
            throw new IllegalArgumentException("publishedAt is required");
        }
        if (payload.length() > 32_768) {
            throw new IllegalArgumentException("payload is larger than 32KB");
        }
    }
}
