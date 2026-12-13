package dev.meshline.cloud.runtime;

import dev.meshline.broker.EventBroker;
import dev.meshline.cloud.api.ApiException;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RuntimeRegistry {
    private final ConcurrentHashMap<UUID, EventBroker> runtimes = new ConcurrentHashMap<>();

    public EventBroker attach(UUID brokerId) {
        return runtimes.computeIfAbsent(brokerId, ignored -> new EventBroker());
    }

    public Optional<EventBroker> find(UUID brokerId) {
        return Optional.ofNullable(runtimes.get(brokerId));
    }

    public EventBroker require(UUID brokerId) {
        EventBroker runtime = runtimes.get(brokerId);
        if (runtime == null) {
            throw ApiException.state("This broker is not running, so it cannot accept traffic");
        }
        return runtime;
    }

    public void discard(UUID brokerId) {
        runtimes.remove(brokerId);
    }

    public void clear() {
        runtimes.clear();
    }
}
