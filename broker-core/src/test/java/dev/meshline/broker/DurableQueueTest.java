package dev.meshline.broker;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DurableQueueTest {
    private final Instant now = Instant.parse("2026-12-12T15:00:00Z");
    private final Duration lockFor = Duration.ofSeconds(30);

    @Test
    void ackRemovesAndSecondAckIsUnknown() {
        DurableQueue queue = queue(3);
        queue.enqueue(envelope("one"));
        DeliveryView delivery = queue.receive(now, lockFor).orElseThrow();
        assertEquals(1, delivery.deliveryCount());
        assertEquals(SettleOutcome.ACKED, queue.ack(delivery.receipt()));
        assertEquals(SettleOutcome.UNKNOWN_RECEIPT, queue.ack(delivery.receipt()));
        assertEquals(0, queue.stats().pending());
        assertEquals(0, queue.stats().inflight());
    }

    @Test
    void nackRequeuesUntilMaxThenDeadLetters() {
        DurableQueue queue = queue(3);
        queue.enqueue(envelope("settle-me"));
        SettleOutcome last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            DeliveryView delivery = queue.receive(now, lockFor).orElseThrow();
            assertEquals(attempt, delivery.deliveryCount());
            last = queue.nack(delivery.receipt(), now);
        }
        assertEquals(SettleOutcome.DEAD_LETTERED, last);
        assertEquals(1, queue.stats().dead());
        assertEquals(0, queue.stats().pending());
        assertTrue(queue.deadLetters().get(0).deadReason().contains("3"));
    }

    @Test
    void expiredLockIsAConsumerFailure() {
        DurableQueue queue = queue(2);
        queue.enqueue(envelope("orphan"));
        DeliveryView delivery = queue.receive(now, Duration.ofSeconds(5)).orElseThrow();
        Optional<DeliveryView> again = queue.receive(now.plusSeconds(5), lockFor);
        assertTrue(again.isPresent());
        assertEquals(2, again.get().deliveryCount());
        assertEquals(SettleOutcome.UNKNOWN_RECEIPT, queue.ack(delivery.receipt()));
    }

    @Test
    void nullEnvelopeIsRejected() {
        DurableQueue queue = queue(1);
        assertThrows(IllegalArgumentException.class, () -> queue.enqueue(null));
    }

    @Test
    void replayReturnsADeadLetterToPending() {
        DurableQueue queue = queue(1);
        Envelope envelope = envelope("dead");
        queue.enqueue(envelope);
        DeliveryView delivery = queue.receive(now, lockFor).orElseThrow();
        assertEquals(SettleOutcome.DEAD_LETTERED, queue.nack(delivery.receipt(), now));
        assertTrue(queue.replay(envelope.id().value()));
        assertEquals(1, queue.stats().pending());
        assertEquals(0, queue.stats().dead());
    }

    @Test
    void concurrentAcksSettleOnce() throws Exception {
        DurableQueue queue = queue(3);
        queue.enqueue(envelope("once"));
        DeliveryView delivery = queue.receive(now, lockFor).orElseThrow();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<SettleOutcome>> tasks = List.of(
                    () -> queue.ack(delivery.receipt()),
                    () -> queue.ack(delivery.receipt()));
            Set<SettleOutcome> outcomes = new java.util.HashSet<>();
            for (Future<SettleOutcome> future : pool.invokeAll(tasks)) {
                outcomes.add(future.get());
            }
            assertEquals(Set.of(SettleOutcome.ACKED, SettleOutcome.UNKNOWN_RECEIPT), outcomes);
        } finally {
            pool.shutdownNow();
        }
    }

    private static DurableQueue queue(int max) {
        return new DurableQueue(new QueueName("settlement.inbound"), max);
    }

    private Envelope envelope(String payload) {
        return new Envelope(MessageId.random(), new TopicName("payments/settlement/post"), payload, now);
    }
}
