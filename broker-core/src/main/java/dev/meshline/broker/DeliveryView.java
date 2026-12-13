package dev.meshline.broker;

import java.util.UUID;

/** Immutable snapshot safe to hand to another thread. */
public record DeliveryView(
        UUID messageId,
        String topic,
        String payload,
        int deliveryCount,
        String receipt,
        String queue,
        String deadReason
) {
}
