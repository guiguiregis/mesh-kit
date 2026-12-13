package dev.meshline.cloud.service;

import dev.meshline.cloud.domain.SequenceRepository;
import dev.meshline.cloud.domain.SequenceRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Sequences {
    private final Allocator allocator;

    public Sequences(Allocator allocator) {
        this.allocator = allocator;
    }

    public long next(String name) {
        synchronized (this) {
            return allocator.allocate(name);
        }
    }

    @Service
    public static class Allocator {
        private final SequenceRepository repository;

        public Allocator(SequenceRepository repository) {
            this.repository = repository;
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public long allocate(String name) {
            SequenceRow row = repository.findById(name).orElseGet(() -> repository.save(new SequenceRow(name, 0)));
            row.setValue(row.getValue() + 1);
            repository.saveAndFlush(row);
            return row.getValue();
        }
    }
}
