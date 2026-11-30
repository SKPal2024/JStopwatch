public class LapRecord {

    private final int lapNumber;
    private final long lapTime;    // time of this lap only (ms)
    private final long totalTime;  // total elapsed time at this lap (ms)

    public LapRecord(int lapNumber, long lapTime, long totalTime) {
        this.lapNumber = lapNumber;
        this.lapTime = lapTime;
        this.totalTime = totalTime;
    }

    public int getLapNumber() {
        return lapNumber;
    }

    public long getLapTime() {
        return lapTime;
    }

    public long getTotalTime() {
        return totalTime;
    }

    @Override
    public String toString() {
        return String.format("Lap %d: %s (Total %s)",
                lapNumber,
                StopwatchUtils.formatTime(lapTime),
                StopwatchUtils.formatTime(totalTime));
    }
}
