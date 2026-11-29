package stopwatch.cli;

import stopwatch.core.Lap;
import stopwatch.core.Snapshot;
import stopwatch.core.Stopwatch;
import stopwatch.core.StopwatchException;
import stopwatch.core.TimeFormat;
import stopwatch.io.LapLogger;
import stopwatch.io.LogException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Command-line interface. The main thread blocks on keyboard input while an
 * optional "cli-ticker" thread repaints the live time, both sharing one Stopwatch.
 */
public final class ConsoleApp {

    private final Stopwatch stopwatch;
    private final LapLogger logger;
    private final PrintStream out = System.out;
    private final Object printLock = new Object(); // keeps ticker and command output from interleaving

    public ConsoleApp(Stopwatch stopwatch, LapLogger logger) {
        this.stopwatch = stopwatch;
        this.logger = logger;
    }

    /** Runs the command loop. Returns true if the user asked to quit, false on end of input. */
    public boolean run() {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        printHelp();
        try {
            while (true) {
                out.print("stopwatch> ");
                out.flush();
                String line = in.readLine();
                if (line == null) return false;            // stdin closed (EOF)
                String cmd = line.trim().toLowerCase();
                if (cmd.isEmpty()) continue;
                if (cmd.equals("q") || cmd.equals("quit") || cmd.equals("exit")) return true;
                execute(cmd, in);
            }
        } catch (IOException e) {
            System.err.println("Console input error: " + e.getMessage());
            return false;
        }
    }

    private void execute(String cmd, BufferedReader in) throws IOException {
        try {
            switch (cmd) {
                case "s", "start", "resume" -> { stopwatch.start(); say("Running.  " + now()); }
                case "p", "pause", "stop"   -> { stopwatch.pause(); say("Paused at " + now()); }
                case "l", "lap"             -> printLap(stopwatch.lap());
                case "r", "reset"           -> { long t = stopwatch.snapshot().elapsedNanos();
                                                 stopwatch.reset();
                                                 say("Reset. Session ended at " + TimeFormat.format(t) + " (saved to log)."); }
                case "t", "time"            -> say(now() + "  [" + stopwatch.snapshot().state() + "]");
                case "v", "laps"            -> printLaps(stopwatch.snapshot());
                case "w", "watch"           -> watch(in);
                case "h", "history"         -> printHistory();
                case "?", "help"            -> printHelp();
                default                     -> say("Unknown command '" + cmd + "'. Type ? for help.");
            }
        } catch (StopwatchException e) {
            say("! " + e.getMessage());        // invalid state transition: tell the user, keep going
        } catch (LogException e) {
            say("! Log unavailable: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ live view (second thread)

    private void watch(BufferedReader in) throws IOException {
        say("Live view:  [Enter] = lap (starts if idle)   p = pause/resume   x = back to menu");
        AtomicBoolean live = new AtomicBoolean(true);

        Thread ticker = new Thread(() -> {
            while (live.get()) {
                Snapshot s = stopwatch.snapshot();
                synchronized (printLock) {
                    out.printf("\r  %s   lap %s   [%-7s] laps: %d   ",
                            TimeFormat.format(s.elapsedNanos()), TimeFormat.format(s.currentLapNanos()),
                            s.state(), s.laps().size());
                    out.flush();
                }
                try {
                    Thread.sleep(47);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }, "cli-ticker");
        ticker.setDaemon(true);
        ticker.start();

        try {
            while (true) {
                String line = in.readLine();
                if (line == null) break;
                String c = line.trim().toLowerCase();
                if (c.equals("x") || c.equals("q")) break;
                try {
                    if (c.isEmpty() || c.equals("l")) {
                        if (stopwatch.snapshot().state() == Stopwatch.State.IDLE) stopwatch.start();
                        else printLap(stopwatch.lap());
                    } else if (c.equals("p") || c.equals("s")) {
                        stopwatch.toggle();
                    } else if (c.equals("r")) {
                        stopwatch.reset();
                    }
                } catch (StopwatchException e) {
                    say("\r! " + e.getMessage());
                }
            }
        } finally {
            live.set(false);
            ticker.interrupt();
            try {
                ticker.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            out.println();
        }
    }

    // ------------------------------------------------------------------ output helpers

    private String now() {
        return TimeFormat.format(stopwatch.snapshot().elapsedNanos());
    }

    private void say(String msg) {
        synchronized (printLock) {
            out.println(msg);
        }
    }

    private void printLap(Lap lap) {
        say(String.format("\r  Lap %3d   %s   total %s          ",
                lap.number(), TimeFormat.format(lap.lapNanos()), TimeFormat.format(lap.totalNanos())));
    }

    private void printLaps(Snapshot s) {
        if (s.laps().isEmpty()) {
            say("No laps in the current session.");
            return;
        }
        StringBuilder b = new StringBuilder();
        b.append("  Session ").append(s.sessionId()).append('\n');
        b.append("  Lap   Lap time       Total\n");
        b.append("  ---   ------------   ------------\n");
        for (Lap lap : s.laps()) {
            String tag = lap.number() == s.bestLap() ? "  <- best" : lap.number() == s.worstLap() ? "  <- slowest" : "";
            b.append(String.format("  %3d   %s   %s%s%n", lap.number(),
                    TimeFormat.format(lap.lapNanos()), TimeFormat.format(lap.totalNanos()), tag));
        }
        say(b.toString());
    }

    private void printHistory() throws LogException {
        List<String> rows = logger.readRecent(15);
        if (rows.isEmpty()) {
            say("Log is empty: " + logger.file());
            return;
        }
        StringBuilder b = new StringBuilder("  Last " + rows.size() + " entries of " + logger.file() + "\n");
        b.append("  Timestamp                Session           Event   Lap  Lap time      Total\n");
        for (String row : rows) {
            String[] f = row.split(",", -1);
            if (f.length < 6) continue; // skip malformed lines rather than crashing
            b.append(String.format("  %-23s  %-16s  %-6s  %3s  %-12s  %s%n", f[0], f[1], f[2], f[3], f[4], f[5]));
        }
        say(b.toString());
    }

    private void printHelp() {
        say("""
                +--------------------------------------------------------+
                |  JStopwatch  -  commands                               |
                |    s  start / resume        p  pause                   |
                |    l  record lap            r  reset (ends session)    |
                |    t  show time             v  laps this session       |
                |    w  live view             h  history from log file   |
                |    ?  help                  q  quit                    |
                +--------------------------------------------------------+""");
    }
}
