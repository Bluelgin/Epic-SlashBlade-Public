package dev.bluelgin.slashbladeef.combat.ability;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.function.Predicate;

/** Single-thread, bounded FIFO within each due tick. Taking a batch before
 * executing prevents tasks enqueued by callbacks from re-entering that batch. */
final class TickQueue<T> {
    private record Entry<T>(long tick, long sequence, T value) {}
    private final int capacity;
    private long sequence;
    private final PriorityQueue<Entry<T>> entries = new PriorityQueue<>(
            Comparator.<Entry<T>>comparingLong(Entry::tick).thenComparingLong(Entry::sequence));

    TickQueue(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity");
        this.capacity = capacity;
    }

    boolean offer(long tick, T value) {
        Objects.requireNonNull(value);
        if (entries.size() >= capacity) return false;
        return entries.offer(new Entry<>(tick, sequence++, value));
    }

    List<T> takeDue(long now, int limit) {
        List<T> due = new ArrayList<>();
        while (due.size() < limit && !entries.isEmpty() && entries.peek().tick() <= now)
            due.add(entries.remove().value());
        return due;
    }

    List<T> removeIf(Predicate<T> predicate) {
        List<T> removed = new ArrayList<>();
        entries.removeIf(entry -> {
            if (!predicate.test(entry.value())) return false;
            removed.add(entry.value());
            return true;
        });
        return removed;
    }

    int size() { return entries.size(); }
}
