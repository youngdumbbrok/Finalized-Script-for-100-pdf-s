package PDFautomation.pdfdownload.util;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Simple logging utility that writes to both console and file.
 * Thread-safe for concurrent workers.
 */
public class SimpleLogger {
    private static PrintWriter fileWriter;
    private static final Object LOCK = new Object();
    private static final DateTimeFormatter TIMESTAMP_FORMAT = 
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /**
     * Initialize the logger with a file path.
     */
    public static void init(String logFilePath) throws IOException {
        synchronized (LOCK) {
            if (fileWriter != null) {
                fileWriter.close();
            }
            fileWriter = new PrintWriter(new FileWriter(logFilePath, true));
        }
    }

    /**
     * Log a message to both console and file with timestamp.
     */
    public static void log(String message) {
        synchronized (LOCK) {
            String timestamp = LocalDateTime.now().format(TIMESTAMP_FORMAT);
            String formatted = timestamp + " | " + message;
            System.out.println(formatted);
            if (fileWriter != null) {
                fileWriter.println(formatted);
                fileWriter.flush();
            }
        }
    }

    /**
     * Close the logger and flush any remaining data.
     */
    public static void close() {
        synchronized (LOCK) {
            if (fileWriter != null) {
                fileWriter.close();
                fileWriter = null;
            }
        }
    }
}
