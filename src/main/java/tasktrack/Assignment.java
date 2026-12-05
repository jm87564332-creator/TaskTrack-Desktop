package tasktrack;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Objects;
import java.util.UUID;

/** Immutable committed record. Derived deadline states are never persisted. */
public final class Assignment {
    public enum Priority { HIGH, MEDIUM, LOW }
    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    public final String id, course, title;
    public final Instant due;
    public final Priority priority;
    public final boolean completed;
    public final long creationOrder;

    public Assignment(String id, String course, String title, Instant due,
                      Priority priority, boolean completed, long creationOrder) {
        this.id = Objects.requireNonNull(id, "Missing record ID");
        if (!UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException("Invalid record ID");
        this.course = text(course, 100, "Course");
        this.title = text(title, 200, "Title");
        this.due = Objects.requireNonNull(due, "Missing deadline");
        this.priority = Objects.requireNonNull(priority, "Missing priority");
        if (creationOrder < 0) throw new IllegalArgumentException("Invalid creation order");
        this.creationOrder = creationOrder;
        this.completed = completed;
    }

    private static String text(String value, int limit, String field) {
        if (value == null) throw new IllegalArgumentException(field + " is required");
        String result = value.trim();
        if (result.isEmpty() || result.codePointCount(0, result.length()) > limit)
            throw new IllegalArgumentException(field + " must contain 1-" + limit + " characters");
        if (result.indexOf('\n') >= 0 || result.indexOf('\r') >= 0)
            throw new IllegalArgumentException(field + " must be a single line");
        return result;
    }

    public static Instant parseDate(String input, ZoneId zone) {
        LocalDateTime local = LocalDateTime.parse(input.trim(), DATE);
        // Reject daylight-saving gaps and ambiguous times instead of silently moving a deadline.
        if (zone.getRules().getValidOffsets(local).size() != 1)
            throw new IllegalArgumentException("Ambiguous or nonexistent local time");
        return local.atZone(zone).toInstant();
    }

    public Assignment edit(String course, String title, Instant due, Priority priority) {
        return new Assignment(id, course, title, due, priority, completed, creationOrder);
    }

    public Assignment completed(boolean value) {
        return new Assignment(id, course, title, due, priority, value, creationOrder);
    }
}
