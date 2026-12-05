package tasktrack;

import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Versioned UTF-8 local store with an OS file lock and atomic replacement. */
public final class FileStore implements AutoCloseable {
    private final Path path;
    private final FileChannel channel;
    private final FileLock lock;

    public FileStore(Path requested) throws IOException {
        path = requested.toAbsolutePath().normalize();
        Files.createDirectories(path.getParent());
        FileChannel opened = FileChannel.open(path.resolveSibling(path.getFileName() + ".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock acquired;
        try {
            acquired = opened.tryLock();
            if (acquired == null) throw new IOException("TaskTrack is already using this data folder");
        } catch (IOException | OverlappingFileLockException e) {
            opened.close();
            throw new IOException("Cannot acquire data lock; another TaskTrack instance may be running", e);
        }
        channel = opened;
        lock = acquired;
    }

    public Path path() { return path; }

    public List<Assignment> load() throws IOException {
        ensureOpen();
        if (!Files.exists(path)) return new ArrayList<>();
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { p.load(reader); }
        catch (IllegalArgumentException error) { throw new IOException("Malformed data file; original preserved: " + path,error); }
        try {
            if (!"1".equals(p.getProperty("version"))) throw new IllegalArgumentException("Unsupported file version");
            int count = Integer.parseInt(required(p, "count"));
            if (count < 0 || count > 10000) throw new IllegalArgumentException("Invalid record count");
            List<Assignment> result = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                String key = "task." + i + ".";
                String done = required(p, key + "completed");
                if (!done.equals("true") && !done.equals("false")) throw new IllegalArgumentException("Invalid status");
                result.add(new Assignment(required(p, key + "id"), required(p, key + "course"),
                        required(p, key + "title"), Instant.parse(required(p, key + "due")),
                        Assignment.Priority.valueOf(required(p, key + "priority")), Boolean.parseBoolean(done),
                        Long.parseLong(required(p, key + "order"))));
            }
            if (p.size() != 2 + count * 7) throw new IllegalArgumentException("Unexpected fields or inconsistent record count");
            validate(result);
            return result;
        } catch (RuntimeException e) {
            throw new IOException("Data file is invalid or unsupported. Original file preserved: " + path, e);
        }
    }

    private static String required(Properties p, String key) {
        String value = p.getProperty(key);
        if (value == null) throw new IllegalArgumentException("Missing field: " + key);
        return value;
    }

    private static void validate(List<Assignment> items) {
        if (items.size() > 10000) throw new IllegalArgumentException("Too many assignments");
        Set<String> ids = new HashSet<>();
        Set<Long> orders = new HashSet<>();
        for (Assignment a : items)
            if (!ids.add(a.id) || !orders.add(a.creationOrder))
                throw new IllegalArgumentException("Duplicate record identity or creation order");
    }

    public void save(List<Assignment> items) throws IOException {
        ensureOpen();
        validate(items);
        Properties p = new Properties();
        p.setProperty("version", "1");
        p.setProperty("count", Integer.toString(items.size()));
        for (int i = 0; i < items.size(); i++) {
            Assignment a = items.get(i);
            String key = "task." + i + ".";
            p.setProperty(key + "id", a.id); p.setProperty(key + "course", a.course);
            p.setProperty(key + "title", a.title); p.setProperty(key + "due", a.due.toString());
            p.setProperty(key + "priority", a.priority.name());
            p.setProperty(key + "completed", Boolean.toString(a.completed));
            p.setProperty(key + "order", Long.toString(a.creationOrder));
        }
        Path temp = Files.createTempFile(path.getParent(), "tasktrack-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                p.store(writer, "TaskTrack local records; version 1");
            }
            try (FileChannel output = FileChannel.open(temp, StandardOpenOption.WRITE)) { output.force(true); }
            // Refuse a non-atomic fallback: a failed write must not silently clear committed records.
            replaceAtomically(temp);
        } finally { Files.deleteIfExists(temp); }
    }

    private void replaceAtomically(Path temp) throws IOException {
        // A short-lived Windows sharing conflict can clear while the original file stays intact.
        for (int attempt = 0; ; attempt++) {
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AccessDeniedException busy) {
                if (attempt == 3) throw busy;
                try {
                    Thread.sleep(25L << attempt);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while saving", stop);
                }
            }
        }
    }

    private void ensureOpen() throws IOException {
        if (!lock.isValid()) throw new IOException("Data store is closed");
    }

    @Override public void close() throws IOException {
        try { if (lock.isValid()) lock.release(); } finally { channel.close(); }
    }
}
