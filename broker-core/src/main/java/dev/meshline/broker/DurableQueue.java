package dev.meshline.broker;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Guaranteed delivery for one queue.
 *
 * <p>Locking: every mutation and snapshot takes {@code lock}. Callers must not
 * invoke this queue while holding the broker lock (the broker snapshots queues,
 * drops its lock, then enqueues). A receipt settles at most once.
 * A delivery that is not settled before its lock expires is treated as a
 * consumer failure: it is requeued or dead-lettered, and the delivery count stands.
 */
public final class DurableQueue {
    private final QueueName name;
    private final int maxDeliveries;
    private final ReentrantLock lock = new ReentrantLock();
    private final ArrayDeque<Delivery> pending = new ArrayDeque<>();
    private final ArrayDeque<Delivery> dead = new ArrayDeque<>();
    private final LinkedHashMap<String, Delivery> inflight = new LinkedHashMap<>();
    private TopicFilter filter = new TopicFilter(">");

    public DurableQueue(QueueName name, int maxDeliveries) {
        if (name == null) {
            throw new IllegalArgumentException("queue name is required");
        }
        if (maxDeliveries < 1 || maxDeliveries > 20) {
            throw new IllegalArgumentException("maxDeliveries must be between 1 and 20");
        }
        this.name = name;
        this.maxDeliveries = maxDeliveries;
    }

    public QueueName name() {
        return name;
    }

    public void subscribe(TopicFilter topicFilter) {
        if (topicFilter == null) {
            throw new IllegalArgumentException("subscription filter is required");
        }
        lock.lock();
        try {
            this.filter = topicFilter;
        } finally {
            lock.unlock();
        }
    }

    public boolean enqueue(Envelope envelope) {
        if (envelope == null) {
            throw new IllegalArgumentException("envelope is required");
        }
        lock.lock();
        try {
            if (contains(envelope.id().value())) {
                return false;
            }
            pending.addLast(Delivery.fresh(envelope));
            return true;
        } finally {
            lock.unlock();
        }
    }

    public Optional<DeliveryView> receive(Instant now, Duration lockFor) {
        if (now == null || lockFor == null || lockFor.isZero() || lockFor.isNegative()) {
            throw new IllegalArgumentException("receive requires a clock time and a positive lock");
        }
        lock.lock();
        try {
            reclaimExpired(now);
            Delivery next = pending.pollFirst();
            if (next == null) {
                return Optional.empty();
            }
            next.deliveryCount++;
            next.lockedUntil = now.plus(lockFor);
            next.receipt = UUID.randomUUID().toString();
            inflight.put(next.receipt, next);
            return Optional.of(view(next));
        } finally {
            lock.unlock();
        }
    }

    public SettleOutcome ack(String receipt) {
        lock.lock();
        try {
            Delivery delivery = takeInflight(receipt);
            if (delivery == null) {
                return SettleOutcome.UNKNOWN_RECEIPT;
            }
            delivery.receipt = null;
            return SettleOutcome.ACKED;
        } finally {
            lock.unlock();
        }
    }

    public SettleOutcome nack(String receipt, Instant now) {
        if (now == null) {
            throw new IllegalArgumentException("nack requires a clock time");
        }
        lock.lock();
        try {
            reclaimExpired(now);
            Delivery delivery = takeInflight(receipt);
            if (delivery == null) {
                return SettleOutcome.UNKNOWN_RECEIPT;
            }
            return parkAfterFailure(delivery);
        } finally {
            lock.unlock();
        }
    }

    public List<DeliveryView> deadLetters() {
        lock.lock();
        try {
            List<DeliveryView> copy = new ArrayList<>();
            for (Delivery delivery : dead) {
                copy.add(view(delivery));
            }
            return List.copyOf(copy);
        } finally {
            lock.unlock();
        }
    }

    public boolean replay(UUID messageId) {
        if (messageId == null) {
            throw new IllegalArgumentException("message id is required");
        }
        lock.lock();
        try {
            Iterator<Delivery> iterator = dead.iterator();
            while (iterator.hasNext()) {
                Delivery delivery = iterator.next();
                if (delivery.envelope.id().value().equals(messageId)) {
                    iterator.remove();
                    delivery.deliveryCount = 0;
                    delivery.receipt = null;
                    delivery.deadReason = null;
                    delivery.lockedUntil = null;
                    pending.addLast(delivery);
                    return true;
                }
            }
            return false;
        } finally {
            lock.unlock();
        }
    }

    public QueueStats stats() {
        lock.lock();
        try {
            return new QueueStats(name.value(), pending.size(), inflight.size(), dead.size(), maxDeliveries, filter.value());
        } finally {
            lock.unlock();
        }
    }

    public int maxDeliveries() {
        return maxDeliveries;
    }

    private Delivery takeInflight(String receipt) {
        if (receipt == null || receipt.isBlank()) {
            return null;
        }
        return inflight.remove(receipt);
    }

    private SettleOutcome parkAfterFailure(Delivery delivery) {
        delivery.receipt = null;
        delivery.lockedUntil = null;
        if (delivery.deliveryCount >= maxDeliveries) {
            delivery.deadReason = "consumer failed after " + delivery.deliveryCount + " deliveries";
            dead.addLast(delivery);
            return SettleOutcome.DEAD_LETTERED;
        }
        pending.addFirst(delivery);
        return SettleOutcome.REQUEUED;
    }

    private void reclaimExpired(Instant now) {
        List<Delivery> expired = new ArrayList<>();
        Iterator<Delivery> iterator = inflight.values().iterator();
        while (iterator.hasNext()) {
            Delivery delivery = iterator.next();
            if (!now.isBefore(delivery.lockedUntil)) {
                iterator.remove();
                expired.add(delivery);
            }
        }
        for (Delivery delivery : expired) {
            parkAfterFailure(delivery);
        }
    }

    private boolean contains(UUID id) {
        for (Delivery delivery : pending) {
            if (delivery.envelope.id().value().equals(id)) {
                return true;
            }
        }
        for (Delivery delivery : inflight.values()) {
            if (delivery.envelope.id().value().equals(id)) {
                return true;
            }
        }
        for (Delivery delivery : dead) {
            if (delivery.envelope.id().value().equals(id)) {
                return true;
            }
        }
        return false;
    }

    private DeliveryView view(Delivery delivery) {
        return new DeliveryView(
                delivery.envelope.id().value(),
                delivery.envelope.topic().value(),
                delivery.envelope.payload(),
                delivery.deliveryCount,
                delivery.receipt,
                name.value(),
                delivery.deadReason);
    }

    private static final class Delivery {
        private final Envelope envelope;
        private int deliveryCount;
        private String receipt;
        private Instant lockedUntil;
        private String deadReason;

        private Delivery(Envelope envelope) {
            this.envelope = envelope;
        }

        static Delivery fresh(Envelope envelope) {
            return new Delivery(envelope);
        }
    }
}
