public final class StopwatchUtils {

    private StopwatchUtils() {
    }

    // Formats milliseconds as HH:MM:SS.mmm
    public static String formatTime(long millis) {

        long hours = millis / 3_600_000;
        long minutes = (millis / 60_000) % 60;
        long seconds = (millis / 1_000) % 60;
        long ms = millis % 1_000;

        return String.format("%02d:%02d:%02d.%03d", hours, minutes, seconds, ms);
    }

    // Compact format for the lap list: MM:SS.mmm (hours shown only when needed)
    public static String formatShort(long millis) {

        long hours = millis / 3_600_000;
        long minutes = (millis / 60_000) % 60;
        long seconds = (millis / 1_000) % 60;
        long ms = millis % 1_000;

        if (hours > 0) {
            return String.format("%d:%02d:%02d.%03d", hours, minutes, seconds, ms);
        }
        return String.format("%02d:%02d.%03d", minutes, seconds, ms);
    }
}
