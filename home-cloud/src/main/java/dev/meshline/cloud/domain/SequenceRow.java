package dev.meshline.cloud.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "id_sequences")
public class SequenceRow {
    @Id
    @Column(length = 40)
    private String name;

    @Column(name = "next_value", nullable = false)
    private long value;

    protected SequenceRow() {
    }

    public SequenceRow(String name, long value) {
        this.name = name;
        this.value = value;
    }

    public long getValue() {
        return value;
    }

    public void setValue(long value) {
        this.value = value;
    }
}
