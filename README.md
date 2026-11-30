# Digital Stopwatch

A stopwatch with a custom-painted dark Swing interface (pure Java, no external libraries)
and a background timing thread. It has START/RESUME, STOP, LAP and RESET buttons, an animated
progress ring, and a lap list with the fastest lap in green and the slowest in red.

Keyboard shortcuts: **Space** start/stop, **L** lap, **R** reset.

## Files

| File | Purpose |
|------|---------|
| `src/StopwatchApplet.java` | The styled window, dial, buttons and lap list; contains `main()` |
| `src/StopwatchThread.java` | Background thread that keeps time and updates the display |
| `src/LapRecord.java` | One lap: lap number, lap time, total time |
| `src/StopwatchUtils.java` | Formats milliseconds as `HH:MM:SS.mmm` |
| `src/FileLogger.java` | Writes each action to `logs/stopwatch_session.txt` |

## Run

Requires Java 8 or newer. From this folder:

```
javac -d out src/*.java
java -cp out StopwatchApplet
```

## Note on Java versions

The project started as a `java.applet.Applet`. The Applet API was deprecated in Java 9
and removed from the JDK entirely in JDK 26, and `appletviewer` was removed in JDK 11,
so applet code no longer compiles or runs on current Java. The UI is now a Swing
`JPanel` shown in a `JFrame`, which works on every Java version from 8 up.
