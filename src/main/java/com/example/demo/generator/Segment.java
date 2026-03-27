package com.example.demo.generator;

import java.util.concurrent.atomic.AtomicLong;

/**
 * A contiguous, pre-reserved block of sequence numbers.
 * Thread-safe: nextValue() uses a CAS loop to guarantee each value is dispensed at most once.
 */
public class Segment {

    private final long start;
    private final long end;
    private final AtomicLong counter;

    public Segment(long start, long end) {
        this.start = start;
        this.end = end;
        this.counter = new AtomicLong(start);
    }

    /**
     * Returns the next available sequence number, or -1 if this segment is exhausted.
     * Atomically claims a value so no two callers ever receive the same number,
     * and no value >= end is ever returned.
     */
    public long nextValue() {
        while (true) {
            long current = counter.get();
            if (current >= end) {
                return -1L;
            }
            if (counter.compareAndSet(current, current + 1)) {
                return current;
            }
        }
    }

    /**
     * Returns the fraction of this segment that has been consumed, in [0.0, 1.0].
     */
    public double usedFraction() {
        long used = counter.get() - start;
        return used / (double) (end - start);
    }

    public long getStart() {
        return start;
    }

    public long getEnd() {
        return end;
    }
}
