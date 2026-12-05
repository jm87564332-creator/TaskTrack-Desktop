package tasktrack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

/** A new scratch folder each time; the regular user's records are never opened. */
final class DemoSession {
    private DemoSession() {}
    static Path newFile() throws IOException {
        Path directory = Files.createTempDirectory("tasktrack-demo-");
        Path file = directory.resolve("assignments.properties");
        directory.toFile().deleteOnExit();
        file.resolveSibling("assignments.properties.lock").toFile().deleteOnExit();
        file.toFile().deleteOnExit();
        return file;
    }
    static void seed(TaskService service, Instant now) throws IOException {
        service.add("数据库", "实验一 · 索引分析", now.minus(Duration.ofMinutes(15)), Assignment.Priority.HIGH);
        service.add("数据库", "实验二 · 查询计划", now.plus(Duration.ofHours(30)), Assignment.Priority.MEDIUM);
        service.add("软件工程", "迭代评审", now.plus(Duration.ofHours(42)), Assignment.Priority.HIGH);
        service.add("程序设计", "练习集", now.plus(Duration.ofDays(4)), Assignment.Priority.LOW);
    }
}
