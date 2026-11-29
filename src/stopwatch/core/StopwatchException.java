package stopwatch.core;

/**
 * Checked exception thrown when an operation is not valid for the stopwatch's
 * current state (e.g. recording a lap while paused, pausing when not running).
 */
public class StopwatchException extends Exception {
    private static final long serialVersionUID = 1L;

    public StopwatchException(String message) {
        super(message);
    }
}
