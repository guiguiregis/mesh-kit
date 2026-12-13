package dev.meshline.broker;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventBrokerTest {
    private final Instant now = Instant.parse("2026-12-12T15:00:00Z");

    @Test
    void publishFansOutOnlyToMatchingQueues() {
        EventBroker broker = broker();
        MessageId id = MessageId.random();
        PublishResult result = broker.publish(id, new TopicName("payments/cards/auth"), "{\"ok\":true}", now);
        assertEquals(2, result.deliveredTo());
        assertEquals(1, broker.stats().get(0).pending());
        assertEquals(1, broker.stats().get(1).pending());
        assertEquals(0, broker.stats().get(2).pending());
    }

    @Test
    void repeatingAMessageIdDoesNotDeliverTwice() {
        EventBroker broker = broker();
        MessageId id = MessageId.random();
        broker.publish(id, new TopicName("payments/cards/auth"), "a", now);
        PublishResult again = broker.publish(id, new TopicName("payments/cards/auth"), "a", now);
        assertTrue(again.duplicate());
        assertEquals(1, broker.stats().get(0).pending());
    }

    @Test
    void unmatchedPublishIsRememberedSoTheRetryStaysADuplicate() {
        EventBroker broker = broker();
        MessageId id = MessageId.random();
        PublishResult result = broker.publish(id, new TopicName("audit/only"), "x", now);
        assertEquals(0, result.deliveredTo());
        assertTrue(broker.publish(id, new TopicName("audit/only"), "x", now).duplicate());
    }

    @Test
    void nullPayloadIsRejectedAndNotRecorded() {
        EventBroker broker = broker();
        MessageId id = MessageId.random();
        assertThrows(IllegalArgumentException.class,
                () -> broker.publish(id, new TopicName("payments/cards/auth"), null, now));
        PublishResult result = broker.publish(id, new TopicName("payments/cards/auth"), "recovered", now);
        assertEquals(false, result.duplicate());
        assertEquals(2, result.deliveredTo());
    }

    @Test
    void publishersAndConsumersConserveMessages() throws Exception {
        EventBroker broker = new EventBroker();
        broker.addQueue(new QueueName("all.events"), 5);
        broker.subscribe(new QueueName("all.events"), new TopicFilter(">"));
        int publishers = 8;
        int each = 40;
        ExecutorService pool = Executors.newFixedThreadPool(publishers);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(publishers);
        for (int i = 0; i < publishers; i++) {
            int publisher = i;
            pool.submit(() -> {
                start.await();
                try {
                    for (int n = 0; n < each; n++) {
                        broker.publish(
                                MessageId.random(),
                                new TopicName("payments/cards/auth"),
                                publisher + ":" + n,
                                now);
                    }
                } finally {
                    done.countDown();
                }
                return null;
            });
        }
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));
        pool.shutdown();

        AtomicInteger acked = new AtomicInteger();
        ExecutorService consumers = Executors.newFixedThreadPool(4);
        List<Runnable> tasks = new ArrayList<>();
        for (int c = 0; c < 4; c++) {
            tasks.add(() -> {
                while (true) {
                    var delivery = broker.receive("all.events", now, Duration.ofSeconds(5));
                    if (delivery.isEmpty()) {
                        return;
                    }
                    SettleOutcome outcome = broker.ack("all.events", delivery.get().receipt());
                    if (outcome == SettleOutcome.ACKED) {
                        acked.incrementAndGet();
                    }
                }
            });
        }
        for (Runnable task : tasks) {
            consumers.submit(task);
        }
        consumers.shutdown();
        assertTrue(consumers.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(publishers * each, acked.get());
        assertEquals(0, broker.stats().get(0).pending());
        assertEquals(0, broker.stats().get(0).inflight());
    }

    private static EventBroker broker() {
        EventBroker broker = new EventBroker();
        broker.addQueue(new QueueName("auth.decision"), 5);
        broker.addQueue(new QueueName("ledger.post"), 5);
        broker.addQueue(new QueueName("settlement.inbound"), 5);
        broker.subscribe(new QueueName("auth.decision"), new TopicFilter("payments/cards/>"));
        broker.subscribe(new QueueName("ledger.post"), new TopicFilter("payments/*/auth"));
        broker.subscribe(new QueueName("settlement.inbound"), new TopicFilter("payments/settlement/>"));
        return broker;
    }
}
