package stopwatch.io;

import stopwatch.core.StopwatchEvent;
import stopwatch.core.StopwatchListener;
import stopwatch.core.TimeFormat;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

/**
 * Asynchronous CSV logger (producer/consumer pattern).
 *
 * Stopwatch threads (producers) only put events on a {@link BlockingQueue}, which
 * is fast and never touches the disk. A single dedicated "log-writer" thread
 * (consumer) takes events off the queue, batches them, and appends them to the file.
 * So slow disk I/O never delays a button press, and only one thread writes the file.
 */
public final class LapLogger implements StopwatchListener, AutoCloseable {

    public static final String HEADER = "timestamp,session,event,lap,lap_time,total_time,lap_ms,total_ms";
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /** Sentinel ("poison pill") telling the writer thread to finish. Compared by identity. */
    private static final StopwatchEvent POISON = new StopwatchEvent(null, null, 0, null, null);

    private final Path file;
    private final BlockingQueue<StopwatchEvent> queue = new LinkedBlockingQueue<>(10_000);
    private final Thread writer;
    private final AtomicLong written = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private volatile String lastError;
    private volatile boolean closed;

    public LapLogger(Path file) throws LogException {
        this.file = file.toAbsolutePath();
        try {
            Path parent = this.file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (Files.notExists(this.file) || Files.size(this.file) == 0) {
                Files.writeString(this.file, HEADER + System.lineSeparator(), StandardCharsets.UTF_8, CREATE, APPEND);
            }
            if (!Files.isWritable(this.file)) {
                throw new LogException("Log file is not writable: " + this.file);
            }
        } catch (IOException e) {
            throw new LogException("Cannot prepare log file " + this.file + " (" + e.getMessage() + ")", e);
        }
        writer = new Thread(this::drainLoop, "log-writer");
        writer.setDaemon(true);
        writer.start();
    }

    // ------------------------------------------------------------------ producer side

    @Override
    public void onEvent(StopwatchEvent event) {
        if (closed) return;
        if (!queue.offer(event)) { // never blocks the caller
            failed.incrementAndGet();
            lastError = "Log queue full - event dropped";
        }
    }

    // ------------------------------------------------------------------ consumer side

    private void drainLoop() {
        List<StopwatchEvent> batch = new ArrayList<>();
        try {
            while (true) {
                batch.add(queue.take());          // blocks until there is work
                queue.drainTo(batch);             // grab everything else that piled up
                boolean stop = batch.remove(POISON);
                writeBatch(batch);
                batch.clear();
                if (stop) return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            queue.drainTo(batch);                 // write what is left before dying
            batch.remove(POISON);
            writeBatch(batch);
        }
    }

    private void writeBatch(List<StopwatchEvent> batch) {
        if (batch.isEmpty()) return;
        // try-with-resources guarantees the writer is flushed and closed even on error
        try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8, CREATE, APPEND)) {
            for (StopwatchEvent e : batch) {
                out.write(toCsv(e));
                out.newLine();
            }
            written.addAndGet(batch.size());
            lastError = null;
        } catch (IOException e) {
            // Do not crash the app because the disk is full / file locked; record and report it.
            failed.addAndGet(batch.size());
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            System.err.println("[log-writer] could not write " + batch.size() + " event(s): " + lastError);
        }
    }

    private static String toCsv(StopwatchEvent e) {
        String ts = LocalDateTime.ofInstant(e.at(), ZoneId.systemDefault()).format(TS);
        String lapNo = e.lap() == null ? "" : String.valueOf(e.lap().number());
        String lapTime = e.lap() == null ? "" : TimeFormat.format(e.lap().lapNanos());
        String lapMs = e.lap() == null ? "" : String.valueOf(e.lap().lapMillis());
        return String.join(",", ts, e.sessionId(), e.type().name(), lapNo, lapTime,
                TimeFormat.format(e.totalNanos()), lapMs, String.valueOf(e.totalNanos() / 1_000_000));
    }

    // ------------------------------------------------------------------ reading

    /** Returns the last {@code limit} data rows of the log file (header excluded), oldest first. */
    public List<String> readRecent(int limit) throws LogException {
        if (limit <= 0) throw new IllegalArgumentException("limit must be positive");
        if (Files.notExists(file)) return List.of();
        Deque<String> tail = new ArrayDeque<>(limit);
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isBlank() || line.startsWith("timestamp,")) continue;
                if (tail.size() == limit) tail.removeFirst();
                tail.addLast(line);
            }
        } catch (IOException e) {
            throw new LogException("Cannot read log file " + file + " (" + e.getMessage() + ")", e);
        }
        return new ArrayList<>(tail);
    }

    /** Whole file contents, for download. */
    public byte[] readAllBytes() throws LogException {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new LogException("Cannot read log file " + file + " (" + e.getMessage() + ")", e);
        }
    }

    // ------------------------------------------------------------------ stats / lifecycle

    public Path file()        { return file; }
    public long written()     { return written.get(); }
    public long failed()      { return failed.get(); }
    public int pending()      { return queue.size(); }
    public String lastError() { return lastError; }

    /** Flushes pending events and stops the writer thread. Safe to call more than once. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            queue.put(POISON);
            writer.join(3_000);
        } catch (InterruptedException e) {
            writer.interrupt();
            Thread.currentThread().interrupt();
        }
    }
}
