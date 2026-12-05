package tasktrack;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;

public final class DeadlineRules {
    private DeadlineRules() {}
    public enum State { COMPLETED, OVERDUE, DUE_SOON, UPCOMING }
    public static final Comparator<Assignment> ORDER = Comparator
            .comparing((Assignment a) -> a.due)
            .thenComparing(a -> a.priority)
            .thenComparingLong(a -> a.creationOrder);
    public static final long WARNING_SECONDS = 48L * 60 * 60;

    public static State state(Assignment a, Instant now) {
        if (a.completed) return State.COMPLETED;
        if (a.due.isBefore(now)) return State.OVERDUE;
        return Duration.between(now, a.due).compareTo(Duration.ofHours(48)) <= 0
                ? State.DUE_SOON : State.UPCOMING;
    }

    /** 48-hour time window, never a measurement of work completed. */
    public static double remainingFraction(Assignment a, Instant now) {
        if (a.completed) return 0;
        Duration remaining = Duration.between(now, a.due);
        double seconds = remaining.getSeconds() + remaining.getNano() / 1_000_000_000.0;
        return Math.max(0, Math.min(1, seconds / WARNING_SECONDS));
    }

    public static String remaining(Assignment a, Instant now) {
        if (a.completed) return "已完成";
        boolean overdue = a.due.isBefore(now);
        Duration delta = Duration.between(now, a.due).abs();
        long minutes = delta.toMinutes();
        if (minutes == 0) return overdue ? "逾期不足1分钟" : delta.isZero() ? "现在截止" : "剩余不足1分钟";
        long days = minutes / 1440, hours = minutes % 1440 / 60, mins = minutes % 60;
        String value = days > 0 ? days + "天 " + hours + "小时" : hours > 0
                ? hours + "小时 " + mins + "分" : mins + "分";
        return (overdue ? "已逾期 " : "还剩 ") + value;
    }

    public static String label(State state) {
        switch (state) {
            case COMPLETED: return "已完成";
            case OVERDUE: return "已逾期";
            case DUE_SOON: return "48小时内截止";
            default: return "尚未临近";
        }
    }
}
