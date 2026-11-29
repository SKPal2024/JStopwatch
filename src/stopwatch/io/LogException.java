package stopwatch.io;

/** Checked exception wrapping low-level I/O failures of the lap log. */
public class LogException extends Exception {
    private static final long serialVersionUID = 1L;

    public LogException(String message) {
        super(message);
    }

    public LogException(String message, Throwable cause) {
        super(message, cause);
    }
}
