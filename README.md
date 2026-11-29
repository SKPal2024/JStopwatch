# JStopwatch: Digital Stopwatch & Lap Time Recorder with File Log

A core-Java (JDK 17+, **no external libraries**) stopwatch with two interfaces that
share one live stopwatch:

* **Website**: a browser UI served by the JDK's built-in HTTP server
  (`com.sun.net.httpserver`). This replaces the old Java Applet: browsers no longer
  run applets, so the Java code runs on the server and the browser shows the UI.
* **CLI**: a terminal menu with a live-ticking view.

Every start, pause, resume, lap and reset is appended to a CSV log file.

## Run

```bat
build.bat
run.bat                 :: web UI at http://localhost:8080  +  CLI in this terminal
run.bat --no-cli        :: website only
run.bat --no-web        :: CLI only
run.bat --port 9090 --log logs\race.csv
```
On Linux/macOS, use `./run.sh` with the same options.

Press **Lap** in the browser and type `v` in the terminal to see the same lap in both.

## How the concepts are covered

| Concept | Where |
|---|---|
| **Multithreading** | `Stopwatch` is guarded by a `ReentrantReadWriteLock`, so many readers run in parallel and writers get exclusive access. Listeners live in a `CopyOnWriteArrayList` and are notified outside the lock. `LapLogger` is a producer/consumer: callers `offer()` to a `BlockingQueue` and a dedicated `log-writer` thread batches the events to disk, with a poison pill for a clean shutdown. `WebServer` runs a fixed pool of 16 `http-worker` threads, and each browser tab holds one for its Server-Sent-Events stream. `ConsoleApp` runs a `cli-ticker` thread that repaints the time while the main thread blocks on input. A shutdown hook thread flushes the log on Ctrl+C. Counters use `AtomicLong`/`AtomicInteger`, and flags are `volatile`. |
| **Applet / CLI interface** | `web/` and `public/` hold the browser UI. `cli/ConsoleApp.java` is the terminal UI. |
| **Exception handling** | Custom checked exceptions: `StopwatchException` (invalid state change), `LogException` (wraps `IOException`) and `ApiException` (carries an HTTP status). The API maps them to **409 / 500 / 400 / 404 / 405**. `BindException` gives "port in use", `NumberFormatException` gives a usage message, and `InvalidPathException` is also caught. If one listener fails, the others still run. Log write failures are counted and shown in the UI instead of crashing the app. try-with-resources and `finally` close every resource. |
| **File I/O** | `LapLogger` creates the folder and header, appends with `BufferedWriter`, reads the last N rows with `BufferedReader` + `ArrayDeque`, and provides the whole file for download. `WebServer` serves the static files from `public/` and blocks path traversal (`../`). |

## Log format (`logs/stopwatch-log.csv`)

```
timestamp,session,event,lap,lap_time,total_time,lap_ms,total_ms
2026-11-29 14:37:02.652,20261129-143702,START,,,00:00:00.000,,0
2026-11-29 14:37:03.473,20261129-143702,LAP,1,00:00:00.817,00:00:00.817,817,817
```

## REST API

`GET /api/state` · `POST /api/start | pause | toggle | lap | reset` ·
`GET /api/stream` (SSE) · `GET /api/log?limit=N` · `GET /api/log/download`

The server listens on **localhost only**.

## Layout

```
src/stopwatch/Main.java            entry point, options, shutdown hook
src/stopwatch/core/                Stopwatch, Lap, Snapshot, events, exception, formatting
src/stopwatch/io/                  LapLogger (async CSV), LogException
src/stopwatch/cli/ConsoleApp.java  terminal interface
src/stopwatch/web/                 WebServer, Json
public/                            index.html, style.css, app.js
```
