package tasktrack;

import javax.swing.*;
import java.awt.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Optional desktop check with synthetic records and the normal 60-second timer. */
public final class DesktopAcceptanceCheck {
    private static TaskTrackApp app;
    private static TaskService service;
    private static FileStore store;

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("tasktrack-desktop-check-");
        Path data = directory.resolve("assignments.properties");
        CountDownLatch tick = new CountDownLatch(1);
        Instant due = Instant.now().plusSeconds(15);
        List<Assignment> records = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            records.add(new Assignment(new UUID(0, i + 1).toString(), "Course " + (i % 3), "Sample " + i,
                    i == 0 ? due : due.plusSeconds(3600L * (i + 1)),
                    Assignment.Priority.values()[i % 3], i > 0 && i % 4 == 0, i));
        }
        try {
            try (FileStore initial = new FileStore(data)) { initial.save(records); }
            System.out.println("ENV Java " + System.getProperty("java.version") + ", " +
                    System.getProperty("os.name") + ", " + System.getProperty("os.arch"));
            System.out.println("DATA 200 synthetic assignments in 3 courses; one real timer cycle.");
            long start = System.nanoTime();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    TaskTrackApp.fonts();
                    store = new FileStore(data);
                    service = new TaskService(store);
                    app = new TaskTrackApp(service, store, Clock.systemDefaultZone());
                    app.setTitle("TaskTrack desktop check - synthetic records");
                    app.setLocation(15, 30);
                    app.setVisible(true);
                    app.timer.addActionListener(e -> tick.countDown());
                } catch (Exception error) { throw new RuntimeException(error); }
            });
            paint();
            measured("load_200_and_show_view", start, 3000);

            measure("delete_save_and_refresh", () -> {
                service.delete(records.get(199).id);
                app.refresh();
                require(service.all().size() == 199, "deletion persists");
            });
            measure("add_save_and_refresh", () -> {
                service.add("Course 1", "Added sample", due.plusSeconds(7200), Assignment.Priority.MEDIUM);
                app.refresh();
                require(service.all().size() == 200, "add restores 200 records");
            });
            measure("edit_save_and_refresh", () -> {
                service.edit(records.get(198).id, "Course 0", "Updated sample", due.plusSeconds(14400), Assignment.Priority.HIGH);
                app.refresh();
                require(service.all().stream().anyMatch(a -> a.id.equals(records.get(198).id) &&
                        a.title.equals("Updated sample")), "edited name publishes after save");
            });
            measure("complete_save_and_refresh", () -> {
                service.complete(records.get(198).id, true);
                app.refresh();
                require(service.visible(null, TaskService.Filter.UNFINISHED).stream()
                        .noneMatch(a -> a.id.equals(records.get(198).id)), "completed item leaves unfinished list");
            });
            measure("course_and_state_filters", () -> {
                app.course.setSelectedIndex(1);
                app.filter.setSelectedIndex(2);
                require(app.model.rows.stream().allMatch(a -> a.course.equals("Course 0") && a.completed),
                        "both filters apply");
                require(app.model.rows.size() == service.summary("Course 0", Instant.now()).completed,
                        "filtered rows match the course completion count");
            });
            SwingUtilities.invokeAndWait(() -> {
                app.course.setSelectedIndex(0);
                app.filter.setSelectedIndex(0);
            });
            measure("refresh_200", () -> app.refresh());

            System.out.println("WAIT for the normal 60000 ms Swing timer.");
            require(tick.await(66, TimeUnit.SECONDS), "real timer fired");
            SwingUtilities.invokeAndWait(() -> {
                require(app.model.now.isAfter(due), "timer refresh passes the sample deadline");
                require(app.model.rows.get(0).id.equals(records.get(0).id) &&
                        app.model.getValueAt(0, 4).equals("已逾期"), "real timer updates the overdue row");
                require(!service.all().get(0).completed, "elapsed time preserves unfinished state");
            });
            System.out.println("PASS real 60-second timer updated the overdue label.");
            SwingUtilities.invokeAndWait(() -> {
                app.dispose();
                app.widget.dispose();
                app.timer.stop();
                try { store.close(); } catch (Exception error) { throw new RuntimeException(error); }
            });
            try (FileStore reopened = new FileStore(data)) {
                List<Assignment> saved = reopened.load();
                require(saved.size() == 200 && saved.stream().anyMatch(a ->
                        a.id.equals(records.get(198).id) && a.completed && a.title.equals("Updated sample")),
                        "reopening retains the saved edit and completion");
            }
            System.out.println("PASS reopen retained 200 records and the saved changes.");
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (app != null) { app.timer.stop(); app.widget.dispose(); app.dispose(); }
                if (store != null) try { store.close(); } catch (Exception ignored) {}
            });
            try (java.util.stream.Stream<Path> files = Files.walk(directory)) {
                for (Path file : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) Files.delete(file);
            }
        }
    }

    private static void measure(String label, TaskTrackApp.Change action) throws Exception {
        long start = System.nanoTime();
        SwingUtilities.invokeAndWait(() -> {
            try { action.run(); }
            catch (Exception error) { throw new RuntimeException(error); }
        });
        paint();
        measured(label, start, 1000);
    }

    private static void paint() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RepaintManager.currentManager(app).paintDirtyRegions();
            Toolkit.getDefaultToolkit().sync();
        });
    }

    private static void measured(String label, long start, int targetMs) {
        double ms = (System.nanoTime() - start) / 1_000_000.0;
        System.out.printf(Locale.ROOT, "MEASURE %s %.2f ms target %d ms%n", label, ms, targetMs);
        require(ms < targetMs, label + " exceeds its target");
    }

    private static void require(boolean success, String message) {
        if (!success) throw new AssertionError(message);
    }
}
