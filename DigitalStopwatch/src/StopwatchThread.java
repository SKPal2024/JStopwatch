import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.List;

public final class StopwatchThread extends Thread {

    private final StopwatchApplet applet;
    private final FileLogger logger = new FileLogger("logs/stopwatch_session.txt");
    private final List<LapRecord> laps = new ArrayList<>();

    private volatile boolean alive = true;
    private boolean running = false;

    private long startTime;     // when the current run started (ms)
    private long accumulated;   // time from earlier runs before a STOP (ms)
    private long lastLapTotal;  // total time at the previous lap (ms)

    public StopwatchThread(StopwatchApplet applet) {
        this.applet = applet;
        setDaemon(true);
        start();
    }

    // Total elapsed time in milliseconds
    public synchronized long getElapsed() {
        if (running) {
            return accumulated + (System.currentTimeMillis() - startTime);
        }
        return accumulated;
    }

    public synchronized void startStopwatch() {
        if (!running) {
            startTime = System.currentTimeMillis();
            running = true;
            logger.log("START");
        }
    }

    public synchronized void stopStopwatch() {
        if (running) {
            accumulated += System.currentTimeMillis() - startTime;
            running = false;
            logger.log("STOP at " + StopwatchUtils.formatTime(accumulated));
        }
    }

    public void recordLap() {
        LapRecord lap;
        synchronized (this) {
            if (!running) {
                return;
            }
            long total = getElapsed();
            lap = new LapRecord(laps.size() + 1, total - lastLapTotal, total);
            lastLapTotal = total;
            laps.add(lap);
        }
        logger.log(lap.toString());
        EventQueue.invokeLater(() -> applet.addLap(lap));
    }

    public void resetStopwatch() {
        synchronized (this) {
            running = false;
            accumulated = 0;
            lastLapTotal = 0;
            laps.clear();
        }
        logger.log("RESET");
        EventQueue.invokeLater(applet::updateTime);
    }

    // Stops the background thread (called when the window closes)
    public void shutdown() {
        alive = false;
        interrupt();
    }

    @Override
    public void run() {
        while (alive) {
            boolean isRunning;
            synchronized (this) {
                isRunning = running;
            }
            if (isRunning) {
                EventQueue.invokeLater(applet::updateTime);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                // woken by shutdown(); loop condition handles exit
            }
        }
    }
}
