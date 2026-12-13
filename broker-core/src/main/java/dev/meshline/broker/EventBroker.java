package dev.meshline.broker;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One event broker: topics fan out to queues that subscribed to them.
 * A repeated publish of the same message id is a no-op so a client retry
 * cannot double-deliver.
 *
 * <p>Lock order is broker lock, then no queue lock. Publish copies the
 * target list under the broker lock and enqueues after releasing it.
 */
public final class EventBroker {
    private final ReentrantLock lock = new ReentrantLock();
    private final LinkedHashMap<String, DurableQueue> queues = new LinkedHashMap<>();
    private final Map<UUID, Integer> published = new HashMap<>();

    public DurableQueue addQueue(QueueName name, int maxDeliveries) {
        if (name == null) {
            throw new IllegalArgumentException("queue name is required");
        }
        lock.lock();
        try {
            if (queues.containsKey(name.value())) {
                throw new IllegalArgumentException("queue already exists: " + name.value());
            }
            DurableQueue queue = new DurableQueue(name, maxDeliveries);
            queues.put(name.value(), queue);
            return queue;
        } finally {
            lock.unlock();
        }
    }

    public void subscribe(QueueName queue, TopicFilter filter) {
        if (queue == null) {
            throw new IllegalArgumentException("queue name is required");
        }
        DurableQueue target = requireQueue(queue.value());
        target.subscribe(filter);
    }

    public PublishResult publish(MessageId id, TopicName topic, String payload, Instant now) {
        if (id == null || topic == null || now == null) {
            throw new IllegalArgumentException("id, topic, and time are required");
        }
        Envelope envelope = new Envelope(id, topic, payload, now);
        List<DurableQueue> targets = new ArrayList<>();
        lock.lock();
        try {
            Integer previous = published.get(id.value());
            if (previous != null) {
                return new PublishResult(id, previous, true);
            }
            for (DurableQueue queue : queues.values()) {
                if (new TopicFilter(queue.stats().filter()).matches(topic)) {
                    targets.add(queue);
                }
            }
            published.put(id.value(), targets.size());
        } finally {
            lock.unlock();
        }
        for (DurableQueue queue : targets) {
            boolean accepted = queue.enqueue(envelope);
            if (!accepted) {
                throw new IllegalStateException("queue rejected a message the broker had not published");
            }
        }
        return new PublishResult(id, targets.size(), false);
    }

    public Optional<DeliveryView> receive(String queue, Instant now, Duration lockFor) {
        return requireQueue(queue).receive(now, lockFor);
    }

    public SettleOutcome ack(String queue, String receipt) {
        return requireQueue(queue).ack(receipt);
    }

    public SettleOutcome nack(String queue, String receipt, Instant now) {
        return requireQueue(queue).nack(receipt, now);
    }

    public List<DeliveryView> deadLetters(String queue) {
        return requireQueue(queue).deadLetters();
    }

    public boolean replay(String queue, UUID messageId) {
        return requireQueue(queue).replay(messageId);
    }

    public List<QueueStats> stats() {
        lock.lock();
        try {
            List<QueueStats> copy = new ArrayList<>();
            for (DurableQueue queue : queues.values()) {
                copy.add(queue.stats());
            }
            return List.copyOf(copy);
        } finally {
            lock.unlock();
        }
    }

    public boolean hasQueue(String name) {
        lock.lock();
        try {
            return queues.containsKey(name);
        } finally {
            lock.unlock();
        }
    }

    private DurableQueue requireQueue(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("queue name is required");
        }
        lock.lock();
        try {
            DurableQueue queue = queues.get(name);
            if (queue == null) {
                throw new IllegalArgumentException("unknown queue: " + name);
            }
            return queue;
        } finally {
            lock.unlock();
        }
    }
}
