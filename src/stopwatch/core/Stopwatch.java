package stopwatch.core;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe stopwatch shared by the CLI thread, the HTTP worker threads and the
 * live-stream threads.
 *
 * Concurrency design:
 *  - All mutable fields are guarded by a {@link ReentrantReadWriteLock}. Many
 *    readers (snapshots taken 20x/second by every open browser tab) can proceed in
 *    parallel; writers (start/pause/lap/reset) get exclusive access.
 *  - Listeners are stored in a {@link CopyOnWriteArrayList} and are notified
 *    <em>outside</em> the lock, so a slow listener can never block the stopwatch.
 *  - Time is measured with {@link System#nanoTime()}, which is monotonic and is
 *    not affected by changes to the wall clock.
 */
public final class Stopwatch {

    public enum State { IDLE, RUNNING, PAUSED }

    public static final int MAX_LAPS = 999;
    private static final DateTimeFormatter SESSION_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final List<StopwatchListener> listeners = new CopyOnWriteArrayList<>();

    // ---- guarded by lock ----
    private State state = State.IDLE;
    private String sessionId = "-";
    private long segmentStart;   // nanoTime when the current running segment began
    private long accumulated;    // nanos accumulated in previous (paused) segments
    private long lastLapMark;    // total elapsed at the previous lap
    private final List<Lap> laps = new ArrayList<>();

    public void addListener(StopwatchListener listener) {
        listeners.add(listener);
    }

    // ------------------------------------------------------------------ commands

    /** Starts a new session, or resumes a paused one. */
    public void start() throws StopwatchException {
        StopwatchEvent event;
        lock.writeLock().lock();
        try {
            event = startLocked();
        } finally {
            lock.writeLock().unlock();
        }
        fire(event);
    }

    public void pause() throws StopwatchException {
        StopwatchEvent event;
        lock.writeLock().lock();
        try {
            event = pauseLocked();
        } finally {
            lock.writeLock().unlock();
        }
        fire(event);
    }

    /** Start/resume if not running, otherwise pause. Atomic: the check and the action happen under one lock. */
    public void toggle() throws StopwatchException {
        StopwatchEvent event;
        lock.writeLock().lock();
        try {
            event = (state == State.RUNNING) ? pauseLocked() : startLocked();
        } finally {
            lock.writeLock().unlock();
        }
        fire(event);
    }

    public Lap lap() throws StopwatchException {
        StopwatchEvent event;
        Lap lap;
        lock.writeLock().lock();
        try {
            if (state != State.RUNNING) {
                throw new StopwatchException(state == State.IDLE
                        ? "Start the stopwatch before recording a lap."
                        : "Cannot record a lap while paused.");
            }
            if (laps.size() >= MAX_LAPS) {
                throw new StopwatchException("Lap limit of " + MAX_LAPS + " reached. Reset to start a new session.");
            }
            long total = elapsedLocked();
            lap = new Lap(laps.size() + 1, total - lastLapMark, total, Instant.now());
            lastLapMark = total;
            laps.add(lap);
            event = new StopwatchEvent(StopwatchEvent.Type.LAP, sessionId, total, lap, lap.recordedAt());
        } finally {
            lock.writeLock().unlock();
        }
        fire(event);
        return lap;
    }

    /** Ends the current session (the final time is logged) and returns to IDLE. */
    public void reset() throws StopwatchException {
        StopwatchEvent event;
        lock.writeLock().lock();
        try {
            if (state == State.IDLE) {
                throw new StopwatchException("Stopwatch is already reset.");
            }
            event = new StopwatchEvent(StopwatchEvent.Type.RESET, sessionId, elapsedLocked(), null, Instant.now());
            state = State.IDLE;
            sessionId = "-";
            accumulated = 0;
            lastLapMark = 0;
            laps.clear();
        } finally {
            lock.writeLock().unlock();
        }
        fire(event);
    }

    // ------------------------------------------------------------------ queries

    public Snapshot snapshot() {
        lock.readLock().lock();
        try {
            return new Snapshot(state, sessionId, elapsedLocked(), laps);
        } finally {
            lock.readLock().unlock();
        }
    }

    // ------------------------------------------------------------------ internals (caller holds write lock)

    private StopwatchEvent startLocked() throws StopwatchException {
        if (state == State.RUNNING) {
            throw new StopwatchException("Stopwatch is already running.");
        }
        StopwatchEvent.Type type;
        if (state == State.IDLE) {
            sessionId = LocalDateTime.now().format(SESSION_ID);
            accumulated = 0;
            lastLapMark = 0;
            laps.clear();
            type = StopwatchEvent.Type.START;
        } else {
            type = StopwatchEvent.Type.RESUME;
        }
        segmentStart = System.nanoTime();
        state = State.RUNNING;
        return new StopwatchEvent(type, sessionId, accumulated, null, Instant.now());
    }

    private StopwatchEvent pauseLocked() throws StopwatchException {
        if (state != State.RUNNING) {
            throw new StopwatchException(state == State.IDLE
                    ? "Stopwatch has not been started."
                    : "Stopwatch is already paused.");
        }
        accumulated += System.nanoTime() - segmentStart;
        state = State.PAUSED;
        return new StopwatchEvent(StopwatchEvent.Type.PAUSE, sessionId, accumulated, null, Instant.now());
    }

    private long elapsedLocked() {
        return state == State.RUNNING ? accumulated + (System.nanoTime() - segmentStart) : accumulated;
    }

    /** Notify listeners outside the lock; one failing listener must not break the others. */
    private void fire(StopwatchEvent event) {
        for (StopwatchListener l : listeners) {
            try {
                l.onEvent(event);
            } catch (RuntimeException e) {
                System.err.println("[stopwatch] listener " + l.getClass().getSimpleName() + " failed: " + e);
            }
        }
    }
}
