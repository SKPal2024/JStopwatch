package stopwatch;

import stopwatch.cli.ConsoleApp;
import stopwatch.core.Stopwatch;
import stopwatch.core.StopwatchException;
import stopwatch.io.LapLogger;
import stopwatch.io.LogException;
import stopwatch.web.WebServer;

import java.io.IOException;
import java.net.BindException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Entry point. By default it starts BOTH the web UI and the CLI on the same Stopwatch,
 * so you can press "Lap" in the browser and see it in the terminal, and the other way round.
 *
 * Usage: java -cp out stopwatch.Main [--port N] [--log FILE] [--public DIR] [--no-web] [--no-cli]
 */
public final class Main {

    public static void main(String[] args) {
        Config cfg;
        try {
            cfg = Config.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            Config.usage();
            System.exit(2);
            return;
        }
        if (cfg.help) {
            Config.usage();
            return;
        }

        Stopwatch stopwatch = new Stopwatch();

        LapLogger logger;
        try {
            logger = new LapLogger(cfg.logFile);
        } catch (LogException e) {
            System.err.println("Fatal: " + e.getMessage());
            System.exit(1);
            return;
        }
        stopwatch.addListener(logger);

        WebServer web = null;
        if (cfg.web) {
            if (!Files.isDirectory(cfg.publicDir)) {
                System.err.println("Fatal: web folder not found: " + cfg.publicDir.toAbsolutePath()
                        + "\n       Run from the project folder or pass --public <dir>.");
                logger.close();
                System.exit(1);
            }
            try {
                web = new WebServer(cfg.port, stopwatch, logger, cfg.publicDir);
                web.start();
            } catch (BindException e) {
                System.err.println("Fatal: port " + cfg.port + " is already in use. Try --port " + (cfg.port + 1));
                logger.close();
                System.exit(1);
            } catch (IOException e) {
                System.err.println("Fatal: could not start web server: " + e.getMessage());
                logger.close();
                System.exit(1);
            }
        }

        // Shutdown hook runs on Ctrl+C or 'q': it ends the session and flushes the log.
        final WebServer webRef = web;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (webRef != null) webRef.stop();
            try {
                stopwatch.reset();          // logs the final time of an unfinished session
            } catch (StopwatchException ignored) {
                // already idle
            }
            logger.close();
            System.out.println("\nLog saved: " + logger.file());
        }, "shutdown-hook"));

        System.out.println("JStopwatch  |  log file: " + logger.file());
        if (web != null) {
            System.out.println("Web UI      |  http://localhost:" + web.port() + "/");
        }

        if (cfg.cli) {
            boolean quit = new ConsoleApp(stopwatch, logger).run();
            if (quit || web == null) {
                System.exit(0);           // triggers the shutdown hook
            }
            System.out.println("\n(console input closed; web server still running, press Ctrl+C to stop)");
        }
        // With --no-cli the non-daemon HTTP threads keep the JVM alive until Ctrl+C.
    }

    /** Command-line options. */
    private static final class Config {
        int port = 8080;
        Path logFile = Path.of("logs", "stopwatch-log.csv");
        Path publicDir = Path.of("public");
        boolean web = true;
        boolean cli = true;
        boolean help;

        static Config parse(String[] args) {
            Config c = new Config();
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                try {
                    switch (a) {
                        case "--port" -> {
                            int p = Integer.parseInt(value(args, ++i, a));
                            if (p < 1 || p > 65535) throw new IllegalArgumentException("port must be 1-65535");
                            c.port = p;
                        }
                        case "--log" -> c.logFile = Path.of(value(args, ++i, a));
                        case "--public" -> c.publicDir = Path.of(value(args, ++i, a));
                        case "--no-web" -> c.web = false;
                        case "--no-cli" -> c.cli = false;
                        case "-h", "--help" -> c.help = true;
                        default -> throw new IllegalArgumentException("unknown option " + a);
                    }
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(a + " needs a number, got '" + args[i] + "'");
                } catch (InvalidPathException e) {
                    throw new IllegalArgumentException("invalid path for " + a + ": " + e.getMessage());
                }
            }
            if (!c.web && !c.cli) throw new IllegalArgumentException("--no-web and --no-cli cannot both be used");
            return c;
        }

        private static String value(String[] args, int i, String opt) {
            if (i >= args.length) throw new IllegalArgumentException(opt + " needs a value");
            return args[i];
        }

        static void usage() {
            System.out.println("""
                    Usage: run [options]
                      --port N        web port (default 8080)
                      --log FILE      CSV log file (default logs/stopwatch-log.csv)
                      --public DIR    folder with the web UI (default public)
                      --no-web        CLI only
                      --no-cli        web only
                    """);
        }
    }
}
