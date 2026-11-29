package stopwatch.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import stopwatch.core.Lap;
import stopwatch.core.Snapshot;
import stopwatch.core.Stopwatch;
import stopwatch.core.StopwatchException;
import stopwatch.io.LapLogger;
import stopwatch.io.LogException;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Web front-end using the JDK's built-in HTTP server.
 *
 * Every request runs on a worker from a fixed thread pool. Each open browser tab
 * holds one worker for its Server-Sent-Events stream (/api/stream), which pushes the
 * stopwatch state whenever it changes. So many threads read the shared Stopwatch
 * at the same time as other threads modify it.
 *
 * REST API:
 *   GET  /api/state            current state as JSON
 *   POST /api/start|pause|toggle|lap|reset
 *   GET  /api/stream           text/event-stream of state updates
 *   GET  /api/log?limit=N      last N rows of the CSV log
 *   GET  /api/log/download     the whole CSV file
 */
public final class WebServer {

    public static final int POOL_SIZE = 16;

    private static final Map<String, String> MIME = Map.of(
            "html", "text/html; charset=utf-8",
            "css", "text/css; charset=utf-8",
            "js", "application/javascript; charset=utf-8",
            "svg", "image/svg+xml",
            "png", "image/png",
            "ico", "image/x-icon");

    private final HttpServer server;
    private final ExecutorService pool;
    private final Stopwatch stopwatch;
    private final LapLogger logger;
    private final Path root;
    private final AtomicInteger streamClients = new AtomicInteger();
    private final AtomicLong requests = new AtomicLong();
    private volatile boolean running;

    /** @throws java.net.BindException if the port is already in use */
    public WebServer(int port, Stopwatch stopwatch, LapLogger logger, Path publicDir) throws IOException {
        this.stopwatch = stopwatch;
        this.logger = logger;
        this.root = publicDir.toAbsolutePath().normalize();

        // Bound to localhost only: the API can change state, so it is not exposed to the network.
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        AtomicInteger seq = new AtomicInteger();
        pool = Executors.newFixedThreadPool(POOL_SIZE, r -> new Thread(r, "http-worker-" + seq.incrementAndGet()));
        server.setExecutor(pool);
        server.createContext("/api/", this::handleApi);
        server.createContext("/", this::handleStatic);
    }

    public void start() {
        running = true;
        server.start();
    }

    public void stop() {
        running = false;          // makes SSE loops exit
        server.stop(1);
        pool.shutdownNow();
        try {
            pool.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public int port() {
        return server.getAddress().getPort();
    }

    // ------------------------------------------------------------------ API

    private void handleApi(HttpExchange ex) {
        requests.incrementAndGet();
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        try {
            switch (path) {
                case "/api/state" -> {
                    expect(method, "GET");
                    sendJson(ex, 200, stateJson(stopwatch.snapshot()));
                }
                case "/api/start", "/api/pause", "/api/toggle", "/api/lap", "/api/reset" -> {
                    expect(method, "POST");
                    switch (path) {
                        case "/api/start"  -> stopwatch.start();
                        case "/api/pause"  -> stopwatch.pause();
                        case "/api/toggle" -> stopwatch.toggle();
                        case "/api/lap"    -> stopwatch.lap();
                        default            -> stopwatch.reset();
                    }
                    sendJson(ex, 200, stateJson(stopwatch.snapshot()));
                }
                case "/api/stream" -> {
                    expect(method, "GET");
                    stream(ex);
                }
                case "/api/log" -> {
                    expect(method, "GET");
                    int limit = intParam(ex, "limit", 50, 1, 1000);
                    sendJson(ex, 200, logJson(logger.readRecent(limit)));
                }
                case "/api/log/download" -> {
                    expect(method, "GET");
                    byte[] csv = logger.readAllBytes();
                    ex.getResponseHeaders().set("Content-Type", "text/csv; charset=utf-8");
                    ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"stopwatch-log.csv\"");
                    send(ex, 200, csv);
                }
                default -> throw new ApiException(404, "Unknown endpoint: " + path);
            }
        } catch (StopwatchException e) {
            sendError(ex, 409, e.getMessage());                     // 409 Conflict: invalid for current state
        } catch (ApiException e) {
            sendError(ex, e.status, e.getMessage());
        } catch (LogException e) {
            sendError(ex, 500, "Log error: " + e.getMessage());
        } catch (IOException e) {
            // Client disconnected mid-response: nothing useful can be sent back.
        } catch (RuntimeException e) {
            System.err.println("[web] unexpected error on " + path + ": " + e);
            sendError(ex, 500, "Internal server error");
        } finally {
            ex.close();
        }
    }

    /** Server-Sent Events: keeps this worker thread busy until the browser disconnects. */
    private void stream(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, 0); // 0 = chunked, open-ended body
        streamClients.incrementAndGet();
        try {
            OutputStream out = ex.getResponseBody();
            out.write("retry: 1500\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            String lastKey = null;
            long lastSent = 0;
            while (running && !Thread.currentThread().isInterrupted()) {
                Snapshot s = stopwatch.snapshot();
                boolean isRunning = s.state() == Stopwatch.State.RUNNING;
                // Push immediately on a state/lap change; otherwise send a periodic resync/heartbeat.
                String key = s.state() + "|" + s.sessionId() + "|" + s.laps().size()
                        + (isRunning ? "" : "|" + s.elapsedNanos());
                long now = System.currentTimeMillis();
                if (!key.equals(lastKey) || now - lastSent >= (isRunning ? 1000 : 3000)) {
                    out.write(("data: " + stateJson(s) + "\n\n").getBytes(StandardCharsets.UTF_8));
                    out.flush();               // throws IOException once the client has gone
                    lastKey = key;
                    lastSent = now;
                }
                Thread.sleep(50);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();  // server shutting down
        } finally {
            streamClients.decrementAndGet();
        }
    }

    // ------------------------------------------------------------------ static files (File I/O)

    private void handleStatic(HttpExchange ex) {
        try {
            String method = ex.getRequestMethod();
            if (!method.equals("GET") && !method.equals("HEAD")) {
                sendError(ex, 405, "Method not allowed");
                return;
            }
            String p = ex.getRequestURI().getPath();
            if (p.equals("/")) p = "/index.html";
            Path file = root.resolve(p.substring(1)).normalize();
            if (!file.startsWith(root)) {                 // blocks ../ path traversal
                sendError(ex, 403, "Forbidden");
                return;
            }
            if (!Files.isRegularFile(file)) {
                sendError(ex, 404, "Not found: " + p);
                return;
            }
            byte[] body = Files.readAllBytes(file);
            ex.getResponseHeaders().set("Content-Type", mimeOf(file));
            ex.getResponseHeaders().set("Cache-Control", "no-cache");
            if (method.equals("HEAD")) {
                ex.sendResponseHeaders(200, -1);
            } else {
                send(ex, 200, body);
            }
        } catch (InvalidPathException e) {
            sendError(ex, 400, "Bad path");
        } catch (IOException e) {
            sendError(ex, 500, "Could not read file");
        } finally {
            ex.close();
        }
    }

    private static String mimeOf(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
        return MIME.getOrDefault(ext, "application/octet-stream");
    }

    // ------------------------------------------------------------------ JSON

    private String stateJson(Snapshot s) {
        StringBuilder b = new StringBuilder(256 + s.laps().size() * 80);
        b.append("{\"state\":").append(Json.str(s.state().name()))
         .append(",\"session\":").append(Json.str(s.sessionId()))
         .append(",\"elapsedMs\":").append(s.elapsedNanos() / 1_000_000)
         .append(",\"best\":").append(s.bestLap())
         .append(",\"worst\":").append(s.worstLap())
         .append(",\"laps\":[");
        List<Lap> laps = s.laps();
        for (int i = 0; i < laps.size(); i++) {
            Lap lap = laps.get(i);
            if (i > 0) b.append(',');
            b.append("{\"n\":").append(lap.number())
             .append(",\"lapMs\":").append(lap.lapMillis())
             .append(",\"totalMs\":").append(lap.totalMillis()).append('}');
        }
        b.append("],\"server\":{")
         .append("\"jvmThreads\":").append(Thread.activeCount())
         .append(",\"poolSize\":").append(POOL_SIZE)
         .append(",\"streams\":").append(streamClients.get())
         .append(",\"requests\":").append(requests.get())
         .append(",\"logWritten\":").append(logger.written())
         .append(",\"logFailed\":").append(logger.failed())
         .append(",\"logPending\":").append(logger.pending())
         .append(",\"logError\":").append(Json.str(logger.lastError()))
         .append(",\"logFile\":").append(Json.str(logger.file().toString()))
         .append("}}");
        return b.toString();
    }

    private String logJson(List<String> rows) {
        StringBuilder b = new StringBuilder("{\"file\":").append(Json.str(logger.file().toString()))
                .append(",\"columns\":[");
        String[] cols = LapLogger.HEADER.split(",");
        for (int i = 0; i < cols.length; i++) {
            if (i > 0) b.append(',');
            b.append(Json.str(cols[i]));
        }
        b.append("],\"rows\":[");
        for (int r = 0; r < rows.size(); r++) {
            if (r > 0) b.append(',');
            String[] f = rows.get(r).split(",", -1);
            b.append('[');
            for (int i = 0; i < f.length; i++) {
                if (i > 0) b.append(',');
                b.append(Json.str(f[i]));
            }
            b.append(']');
        }
        return b.append("]}").toString();
    }

    // ------------------------------------------------------------------ helpers

    private static void expect(String actual, String wanted) throws ApiException {
        if (!actual.equalsIgnoreCase(wanted)) {
            throw new ApiException(405, "Use " + wanted + " for this endpoint");
        }
    }

    private static int intParam(HttpExchange ex, String name, int def, int min, int max) throws ApiException {
        String query = ex.getRequestURI().getRawQuery();
        if (query == null) return def;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
            if (!key.equals(name)) continue;
            String raw = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            try {
                int v = Integer.parseInt(raw.trim());
                if (v < min || v > max) throw new ApiException(400, name + " must be between " + min + " and " + max);
                return v;
            } catch (NumberFormatException e) {
                throw new ApiException(400, name + " must be an integer, got '" + raw + "'");
            }
        }
        return def;
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        send(ex, status, json.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, byte[] body) throws IOException {
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(body);
        }
    }

    /** Best-effort error response; swallows I/O errors because the client may already be gone. */
    private static void sendError(HttpExchange ex, int status, String message) {
        try {
            sendJson(ex, status, "{\"error\":" + Json.str(message) + ",\"status\":" + status + "}");
        } catch (IOException | IllegalStateException ignored) {
            // headers already sent or connection closed
        }
    }

    /** Checked exception carrying an HTTP status code. */
    private static final class ApiException extends Exception {
        private static final long serialVersionUID = 1L;
        final int status;

        ApiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
