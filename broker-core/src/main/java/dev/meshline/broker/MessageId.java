package dev.meshline.broker;

import java.util.UUID;

public record MessageId(UUID value) {
    public MessageId {
        if (value == null) {
            throw new IllegalArgumentException("message id is required");
        }
    }

    public static MessageId random() {
        return new MessageId(UUID.randomUUID());
    }

    public static MessageId parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("message id is required");
        }
        try {
            return new MessageId(UUID.fromString(raw.trim()));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("message id must be a UUID");
        }
    }
}
