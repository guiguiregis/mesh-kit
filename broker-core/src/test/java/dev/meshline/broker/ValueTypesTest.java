package dev.meshline.broker;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValueTypesTest {
    @Test
    void topicNameRejectsNullBlankAndWildcards() {
        assertThrows(IllegalArgumentException.class, () -> new TopicName(null));
        assertThrows(IllegalArgumentException.class, () -> new TopicName("  "));
        assertThrows(IllegalArgumentException.class, () -> new TopicName("payments/*/auth"));
        assertThrows(IllegalArgumentException.class, () -> new TopicName("payments//auth"));
    }

    @Test
    void topicNameEqualityIsCaseSensitiveAndSafeInASet() {
        TopicName left = new TopicName("payments/cards/auth");
        TopicName right = new TopicName("payments/cards/auth");
        TopicName otherCase = new TopicName("payments/cards/Auth");
        assertEquals(left, right);
        assertEquals(left.hashCode(), right.hashCode());
        assertNotEquals(left, otherCase);
        assertNotEquals(left, null);
        Set<TopicName> topics = new HashSet<>();
        topics.add(left);
        assertTrue(topics.contains(right));
    }

    @Test
    void messageIdRejectsNullAndGarbage() {
        assertThrows(IllegalArgumentException.class, () -> new MessageId(null));
        assertThrows(IllegalArgumentException.class, () -> MessageId.parse(null));
        assertThrows(IllegalArgumentException.class, () -> MessageId.parse("not-a-uuid"));
    }

    @Test
    void queueNameRejectsNull() {
        assertThrows(IllegalArgumentException.class, () -> new QueueName(null));
        assertThrows(IllegalArgumentException.class, () -> new QueueName("Auth"));
    }
}
