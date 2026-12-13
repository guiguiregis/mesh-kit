package dev.meshline.broker;

public record QueueName(String value) {
    public QueueName {
        if (value == null || !value.matches("[a-z][a-z0-9._-]{1,62}")) {
            throw new IllegalArgumentException(
                    "queue name must be 2-63 characters, lowercase, and start with a letter");
        }
    }
}
