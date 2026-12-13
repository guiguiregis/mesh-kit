package dev.meshline.broker;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopicFilterTest {
    @Test
    void exactAndSingleLevelAndRest() {
        TopicName topic = new TopicName("payments/cards/auth");
        assertTrue(new TopicFilter("payments/cards/auth").matches(topic));
        assertTrue(new TopicFilter("payments/*/auth").matches(topic));
        assertTrue(new TopicFilter("payments/>").matches(topic));
        assertTrue(new TopicFilter(">").matches(topic));
        assertFalse(new TopicFilter("payments/*").matches(topic));
        assertTrue(new TopicFilter("payments").matches(new TopicName("payments")));
        assertFalse(new TopicFilter("payments").matches(topic));
        assertFalse(new TopicFilter("payments/>").matches(new TopicName("payments")));
        assertFalse(new TopicFilter("payments/*/auth").matches(new TopicName("payments/cards/visa/auth")));
    }

    @Test
    void greaterThanOnlyAtTheEnd() {
        assertThrows(IllegalArgumentException.class, () -> new TopicFilter("payments/>/auth"));
        assertThrows(IllegalArgumentException.class, () -> new TopicFilter("pay*"));
        assertThrows(IllegalArgumentException.class, () -> new TopicFilter(null));
    }

    @Test
    void nullTopicIsRejected() {
        TopicFilter filter = new TopicFilter(">");
        assertThrows(IllegalArgumentException.class, () -> filter.matches(null));
    }
}
