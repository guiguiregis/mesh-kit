package dev.meshline.broker;

/**
 * A concrete publish topic. Wildcards belong on {@link TopicFilter}, never here.
 * Equality is case-sensitive and depends only on the topic string.
 */
public record TopicName(String value) {
    public TopicName {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("topic is required");
        }
        if (value.length() > 255) {
            throw new IllegalArgumentException("topic is too long");
        }
        String[] levels = value.split("/", -1);
        for (String level : levels) {
            if (level.isEmpty()) {
                throw new IllegalArgumentException("topic has an empty level");
            }
            if (level.indexOf('*') >= 0 || level.indexOf('>') >= 0 || level.indexOf(' ') >= 0) {
                throw new IllegalArgumentException("publish topic cannot contain wildcards or spaces");
            }
        }
    }
}
