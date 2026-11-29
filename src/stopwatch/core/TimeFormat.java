package stopwatch.core;

/** Formats nanosecond durations as HH:MM:SS.mmm. */
public final class TimeFormat {
    private TimeFormat() {}

    public static String format(long nanos) {
        long ms = Math.max(0, nanos / 1_000_000);
        long h = ms / 3_600_000;
        long m = (ms / 60_000) % 60;
        long s = (ms / 1_000) % 60;
        long milli = ms % 1_000;
        return String.format("%02d:%02d:%02d.%03d", h, m, s, milli);
    }
}
