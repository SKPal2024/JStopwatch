import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class FileLogger {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final File logFile;

    public FileLogger(String path) {
        logFile = new File(path);
        File parent = logFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
    }

    // Appends one timestamped line to the log file
    public synchronized void log(String message) {
        try (PrintWriter out = new PrintWriter(new FileWriter(logFile, true))) {
            out.println("[" + LocalDateTime.now().format(STAMP) + "] " + message);
        } catch (IOException e) {
            System.err.println("Could not write log: " + e.getMessage());
        }
    }
}
