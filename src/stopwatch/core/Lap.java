package stopwatch.core;

import java.time.Instant;

/** An immutable lap record. Immutable objects can be shared between threads safely. */
public record Lap(int number, long lapNanos, long totalNanos, Instant recordedAt) {
    public long lapMillis()   { return lapNanos / 1_000_000; }
    public long totalMillis() { return totalNanos / 1_000_000; }
}
