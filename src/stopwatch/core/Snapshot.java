package stopwatch.core;

import java.util.Comparator;
import java.util.List;

/**
 * A consistent, immutable view of the stopwatch at one instant. Readers on any
 * thread (CLI ticker, HTTP workers, SSE streams) work on snapshots, so they never
 * see a half-updated state.
 */
public record Snapshot(Stopwatch.State state, String sessionId, long elapsedNanos, List<Lap> laps) {

    public Snapshot {
        laps = List.copyOf(laps); // defensive, unmodifiable copy
    }

    /** Number of the fastest lap, or -1 when fewer than two laps exist. */
    public int bestLap() {
        if (laps.size() < 2) return -1;
        return laps.stream().min(Comparator.comparingLong(Lap::lapNanos)).orElseThrow().number();
    }

    /** Number of the slowest lap, or -1 when fewer than two laps exist. */
    public int worstLap() {
        if (laps.size() < 2) return -1;
        return laps.stream().max(Comparator.comparingLong(Lap::lapNanos)).orElseThrow().number();
    }

    /** Time elapsed in the lap that is currently in progress. */
    public long currentLapNanos() {
        long lastMark = laps.isEmpty() ? 0 : laps.get(laps.size() - 1).totalNanos();
        return elapsedNanos - lastMark;
    }
}
