package dev.meshline.broker;

/**
 * Subscription filter. {@code *} is one whole level. {@code >} is the rest of the
 * topic and only legal as the final level. {@code >} consumes one or more levels,
 * so {@code payments/>} does not match {@code payments}.
 */
public record TopicFilter(String value) {
    public TopicFilter {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("subscription filter is required");
        }
        if (value.length() > 255) {
            throw new IllegalArgumentException("subscription filter is too long");
        }
        String[] levels = value.split("/", -1);
        for (int i = 0; i < levels.length; i++) {
            String level = levels[i];
            if (level.isEmpty()) {
                throw new IllegalArgumentException("subscription filter has an empty level");
            }
            if (">".equals(level)) {
                if (i != levels.length - 1) {
                    throw new IllegalArgumentException("'>' is only valid as the last level");
                }
                continue;
            }
            if ("*".equals(level)) {
                continue;
            }
            if (level.indexOf('*') >= 0 || level.indexOf('>') >= 0 || level.indexOf(' ') >= 0) {
                throw new IllegalArgumentException("wildcard must be a whole level");
            }
        }
    }

    public boolean matches(TopicName topic) {
        if (topic == null) {
            throw new IllegalArgumentException("topic is required");
        }
        return match(value.split("/", -1), 0, topic.value().split("/", -1), 0);
    }

    private static boolean match(String[] pattern, int patternIndex, String[] actual, int actualIndex) {
        if (patternIndex == pattern.length) {
            return actualIndex == actual.length;
        }
        String token = pattern[patternIndex];
        if (">".equals(token)) {
            return patternIndex == pattern.length - 1 && actualIndex < actual.length;
        }
        if (actualIndex == actual.length) {
            return false;
        }
        if ("*".equals(token) || token.equals(actual[actualIndex])) {
            return match(pattern, patternIndex + 1, actual, actualIndex + 1);
        }
        return false;
    }
}
