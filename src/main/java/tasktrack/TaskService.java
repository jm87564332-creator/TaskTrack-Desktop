package tasktrack;

import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/** Pure query rules plus save-before-publish mutations shared by both windows. */
public final class TaskService {
    public enum Filter { UNFINISHED, ALL, COMPLETED }
    private final FileStore store;
    private List<Assignment> items;
    private long nextOrder;

    public TaskService(FileStore store) throws IOException {
        this.store = store;
        items = store.load();
        nextOrder = items.stream().mapToLong(a -> a.creationOrder).max().orElse(-1) + 1;
        if (nextOrder < 0) throw new IOException("Creation order overflow");
    }

    public List<Assignment> all() { return Collections.unmodifiableList(new ArrayList<>(items)); }
    public String dataPath() { return store.path().toString(); }
    public SortedSet<String> courses() { return items.stream().map(a -> a.course).collect(Collectors.toCollection(TreeSet::new)); }

    public List<Assignment> visible(String course, Filter filter) {
        return items.stream().filter(a -> course == null || a.course.equals(course))
                .filter(a -> filter == Filter.ALL || a.completed == (filter == Filter.COMPLETED))
                .sorted(DeadlineRules.ORDER).collect(Collectors.toList());
    }

    public Assignment add(String course, String title, Instant due, Assignment.Priority priority) throws IOException {
        long following = Math.addExact(nextOrder, 1);
        Assignment record = new Assignment(UUID.randomUUID().toString(), course, title, due, priority, false, nextOrder);
        List<Assignment> changed = new ArrayList<>(items); changed.add(record); commit(changed); nextOrder = following;
        return record;
    }

    public void edit(String id, String course, String title, Instant due, Assignment.Priority priority) throws IOException {
        int index = index(id); List<Assignment> changed = new ArrayList<>(items);
        changed.set(index, items.get(index).edit(course, title, due, priority)); commit(changed);
    }

    public void complete(String id, boolean value) throws IOException {
        int index = index(id); List<Assignment> changed = new ArrayList<>(items);
        changed.set(index, items.get(index).completed(value)); commit(changed);
    }

    public void delete(String id) throws IOException {
        List<Assignment> changed = new ArrayList<>(items); changed.remove(index(id)); commit(changed);
    }

    private int index(String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(id)) return i;
        throw new IllegalArgumentException("Assignment no longer exists; refresh and select it again");
    }

    private void commit(List<Assignment> changed) throws IOException { store.save(changed); items = changed; }

    public Summary summary(String course, Instant now) {
        List<Assignment> selected = visible(course, Filter.ALL);
        int completed = (int) selected.stream().filter(a -> a.completed).count();
        int overdue = (int) selected.stream().filter(a -> DeadlineRules.state(a, now) == DeadlineRules.State.OVERDUE).count();
        return new Summary(selected.size(), completed, overdue);
    }

    public static final class Summary {
        public final int total, completed, unfinished, overdue;
        public final double rate;
        Summary(int total, int completed, int overdue) {
            this.total = total; this.completed = completed; this.unfinished = total - completed; this.overdue = overdue;
            this.rate = total == 0 ? 0 : completed * 100.0 / total;
        }
    }
}
