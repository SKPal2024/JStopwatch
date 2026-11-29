package stopwatch.core;

import java.time.Instant;

/** Something that happened to the stopwatch. Passed to listeners such as the file logger. */
public record StopwatchEvent(Type type, String sessionId, long totalNanos, Lap lap, Instant at) {
    public enum Type { START, PAUSE, RESUME, LAP, RESET }
}
