package stopwatch.core;

/** Observer notified after every successful stopwatch state change. */
@FunctionalInterface
public interface StopwatchListener {
    void onEvent(StopwatchEvent event);
}
