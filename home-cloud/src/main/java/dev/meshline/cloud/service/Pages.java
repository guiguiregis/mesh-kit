package dev.meshline.cloud.service;

import dev.meshline.cloud.api.ApiException;
import dev.meshline.cloud.api.Contracts;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.function.ToLongFunction;

public final class Pages {
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private Pages() {
    }

    public static int size(int requested) {
        if (requested < 1) {
            throw ApiException.validation("pageSize must be at least 1");
        }
        return Math.min(requested, MAX_SIZE);
    }

    public static long cursor(String token) {
        if (token == null || token.isBlank()) {
            return Long.MAX_VALUE;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            long value = Long.parseLong(raw);
            if (value < 0) {
                throw new IllegalArgumentException("negative");
            }
            return value;
        } catch (RuntimeException ex) {
            throw ApiException.validation("pageToken is not valid");
        }
    }

    public static <T> Contracts.Page<T> slice(List<T> fetched, int pageSize, ToLongFunction<T> sequence) {
        boolean more = fetched.size() > pageSize;
        List<T> items = more ? List.copyOf(fetched.subList(0, pageSize)) : List.copyOf(fetched);
        String next = null;
        if (more && !items.isEmpty()) {
            long last = sequence.applyAsLong(items.get(items.size() - 1));
            next = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(Long.toString(last).getBytes(StandardCharsets.UTF_8));
        }
        return new Contracts.Page<>(items, next);
    }
}
