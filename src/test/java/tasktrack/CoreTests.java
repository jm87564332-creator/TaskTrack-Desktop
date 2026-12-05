package tasktrack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Dependency-free behavioral tests; data stays inside per-test temporary directories. */
public final class CoreTests {
    private static int checks;
    private static final Instant NOW=Instant.parse("2026-10-30T10:00:00Z");
    private interface Checked { void run() throws Exception; }
    private static void check(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
    private static void failure(Class<? extends Throwable> type,Checked action,String message)throws Exception{
        checks++;try{action.run();}catch(Throwable error){if(type.isInstance(error))return;throw new AssertionError(message,error);}throw new AssertionError(message);
    }
    private static Assignment item(Instant due,Assignment.Priority priority,boolean done,long order){return new Assignment(UUID.randomUUID().toString(),"Course","Title",due,priority,done,order);}
    private static void clean(Path directory)throws IOException{
        // Files.walk is confined to the explicit temporary directory created by this test.
        if(!directory.toAbsolutePath().normalize().getFileName().toString().startsWith("tasktrack-test-"))throw new IOException("Unexpected test directory");
        try(java.util.stream.Stream<Path> files=Files.walk(directory)){for(Path p:(Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator)Files.delete(p);}
    }
    public static void main(String[] args)throws Exception{
        boundaries();validation();workflow();acceptanceDataset();badFilesAndLock();failureRollback();performance();
        System.out.println("PASS "+checks+" behavioral checks: boundaries, sorting, course/status scope, CRUD, Unicode restart, corruption, file lock, rollback, 200-record processing.");
    }
    private static void boundaries(){
        long[] seconds={-1,0,48*3600,48*3600+1};
        DeadlineRules.State[] expected={DeadlineRules.State.OVERDUE,DeadlineRules.State.DUE_SOON,DeadlineRules.State.DUE_SOON,DeadlineRules.State.UPCOMING};
        for(int i=0;i<seconds.length;i++)check(DeadlineRules.state(item(NOW.plusSeconds(seconds[i]),Assignment.Priority.HIGH,false,i),NOW)==expected[i],"deadline boundary "+seconds[i]);
        check(DeadlineRules.state(item(NOW.minusSeconds(60),Assignment.Priority.HIGH,true,9),NOW)==DeadlineRules.State.COMPLETED,"completed overrides overdue");
        check(DeadlineRules.remainingFraction(item(NOW.plusSeconds(86400),Assignment.Priority.LOW,false,0),NOW)==0.5,"24h bar half");
        check(DeadlineRules.remainingFraction(item(NOW.plusSeconds(172800),Assignment.Priority.LOW,false,0),NOW)==1,"48h bar full");
        check(DeadlineRules.remainingFraction(item(NOW,Assignment.Priority.LOW,false,0),NOW)==0,"at deadline bar empty");
        check(DeadlineRules.remainingFraction(item(NOW.minusSeconds(1),Assignment.Priority.LOW,false,0),NOW)==0,"overdue bar clamped");
        check(DeadlineRules.remainingFraction(item(NOW.plusSeconds(864000),Assignment.Priority.LOW,false,0),NOW)==1,"far deadline bar clamped");
        check(DeadlineRules.remaining(item(NOW,Assignment.Priority.LOW,false,0),NOW).equals("现在截止"),"exact deadline wording");
    }
    private static void validation()throws Exception{
        ZoneId zone=ZoneId.of("Asia/Shanghai");
        check(Assignment.parseDate("2026-10-30 18:00",zone).equals(NOW),"local time parsed correctly");
        failure(RuntimeException.class,()->Assignment.parseDate("2026-02-30 18:00",zone),"reject invalid calendar date");
        failure(RuntimeException.class,()->Assignment.parseDate("2026-10-30 25:00",zone),"reject invalid hour");
        failure(RuntimeException.class,()->Assignment.parseDate("2026-03-08 02:30",ZoneId.of("America/New_York")),"reject DST gap");
        failure(IllegalArgumentException.class,()->new Assignment(UUID.randomUUID().toString()," ","title",NOW,Assignment.Priority.LOW,false,0),"reject empty course");
        failure(IllegalArgumentException.class,()->new Assignment(UUID.randomUUID().toString(),"course",String.join("",Collections.nCopies(201,"中")),NOW,Assignment.Priority.LOW,false,0),"reject title overflow");
        String course=String.join("",Collections.nCopies(100,"课")),title=String.join("",Collections.nCopies(200,"作"));
        check(new Assignment(UUID.randomUUID().toString(),course,title,NOW,Assignment.Priority.LOW,false,0).title.equals(title),"accept exact text limits");
    }
    private static void workflow()throws Exception{
        Path dir=Files.createTempDirectory("tasktrack-test-workflow-");Path path=dir.resolve("data.properties");
        String identity;long order;
        try{
            try(FileStore store=new FileStore(path)){
                TaskService service=new TaskService(store);check(service.all().isEmpty(),"first use empty");
                check(service.summary(null,NOW).rate==0,"zero denominator");
                Assignment low=service.add("  软件工程  ","需求报告",NOW.plusSeconds(3600),Assignment.Priority.LOW);
                Assignment high=service.add("软件工程","设计报告",NOW.plusSeconds(3600),Assignment.Priority.HIGH);
                Assignment high2=service.add("软件工程","设计报告",NOW.plusSeconds(3600),Assignment.Priority.HIGH);
                Assignment early=service.add("数据库","实验",NOW.minusSeconds(60),Assignment.Priority.LOW);
                List<Assignment> sorted=service.visible(null,TaskService.Filter.UNFINISHED);
                check(sorted.get(0).id.equals(early.id),"earlier low deadline beats later high priority");
                check(sorted.get(1).id.equals(high.id)&&sorted.get(2).id.equals(high2.id)&&sorted.get(3).id.equals(low.id),"priority and stable creation ties");
                identity=low.id;order=low.creationOrder;
                service.edit(identity,"软件工程","需求报告（已修改）",NOW.plusSeconds(7200),Assignment.Priority.MEDIUM);
                Assignment edited=service.all().stream().filter(a->a.id.equals(identity)).findFirst().get();
                check(edited.creationOrder==order&&edited.title.equals("需求报告（已修改）"),"edit preserves ID/order");
                service.complete(early.id,true);
                check(service.summary(null,NOW).overdue==0,"completed removed from overdue count");
                check(service.visible(null,TaskService.Filter.UNFINISHED).size()==3,"completed leaves unfinished list");
                service.complete(early.id,false);check(service.summary(null,NOW).overdue==1,"reopen restores overdue");
                service.complete(high.id,true);
                TaskService.Summary summary=service.summary(null,NOW);
                check(summary.total==4&&summary.completed==1&&summary.unfinished==3&&summary.overdue==1&&summary.rate==25,"independent expected summary");
                check(service.summary("软件工程",NOW).total==3,"course-scoped summary");
                check(service.visible("软件工程",TaskService.Filter.COMPLETED).size()==1,"course/status intersection");
                check(service.summary("软件工程",NOW).rate==100.0/3,"status query does not change summary denominator");
                check(service.visible("missing",TaskService.Filter.ALL).isEmpty(),"empty course filter");
                service.delete(early.id);check(!service.courses().contains("数据库"),"last course record removed");
                failure(IllegalArgumentException.class,()->service.delete("missing"),"reject stale ID");
            }
            try(FileStore store=new FileStore(path)){
                TaskService service=new TaskService(store);check(service.all().size()==3,"restart record count");
                Assignment loaded=service.all().stream().filter(a->a.id.equals(identity)).findFirst().get();
                check(loaded.creationOrder==order&&loaded.title.equals("需求报告（已修改）")&&loaded.course.equals("软件工程"),"Unicode and identity persist");
                check(service.visible(null,TaskService.Filter.COMPLETED).size()==1,"completion persists");
                Assignment next=service.add("全新课程","作业",NOW.plusSeconds(999),Assignment.Priority.LOW);
                check(next.creationOrder>service.all().get(2).creationOrder,"creation order continues after restart");
            }
        }finally{clean(dir);}
    }
    private static void acceptanceDataset() throws Exception {
        Assignment.Priority high = Assignment.Priority.HIGH;
        Assignment.Priority medium = Assignment.Priority.MEDIUM;
        Assignment.Priority low = Assignment.Priority.LOW;
        String a = "软件工程", b = "数据库", c = "程序设计";
        List<Assignment> expected = Arrays.asList(
                acceptanceItem(0, a, -1, low, false),
                acceptanceItem(1, a, 0, medium, true),
                acceptanceItem(2, a, 2880, high, false),
                acceptanceItem(3, a, 2881, high, false),
                acceptanceItem(4, a, 60, low, false),
                acceptanceItem(5, a, 60, high, false),
                acceptanceItem(6, a, 60, high, false),
                acceptanceItem(7, a, -120, medium, true),
                acceptanceItem(8, b, -1, high, false),
                acceptanceItem(9, b, -1, medium, true),
                acceptanceItem(10, b, 0, low, false),
                acceptanceItem(11, b, 1440, medium, false),
                acceptanceItem(12, b, 2880, low, true),
                acceptanceItem(13, b, 3000, medium, false),
                acceptanceItem(14, c, 1, medium, false),
                acceptanceItem(15, c, 2881, low, true),
                acceptanceItem(16, c, -1440, low, false),
                acceptanceItem(17, c, 60, medium, false),
                acceptanceItem(18, c, 0, high, true),
                acceptanceItem(19, c, 4320, high, true));
        Path dir = Files.createTempDirectory("tasktrack-test-acceptance-");
        Path path = dir.resolve("data.properties");
        try {
            try (FileStore store = new FileStore(path)) {
                store.save(expected);
            }
            try (FileStore store = new FileStore(path)) {
                TaskService service = new TaskService(store);
                List<Assignment> loaded = service.all();
                check(loaded.size() == 20, "acceptance dataset size");
                for (int i = 0; i < expected.size(); i++) {
                    Assignment input = expected.get(i);
                    Assignment output = loaded.get(i);
                    check(input.id.equals(output.id) && input.course.equals(output.course)
                            && input.title.equals(output.title) && input.due.equals(output.due)
                            && input.priority == output.priority && input.completed == output.completed
                            && input.creationOrder == output.creationOrder, "saved fields for record " + i);
                }
                checkScope(service, null, "16,7,8,9,0,18,1,10,14,5,6,17,4,11,2,12,3,15,13,19",
                        "16,8,0,10,14,5,6,17,4,11,2,3,13", "7,9,18,1,12,15,19", 20, 7, 3, 35.0);
                checkScope(service, a, "7,0,1,5,6,4,2,3", "0,5,6,4,2,3", "7,1", 8, 2, 1, 25.0);
                checkScope(service, b, "8,9,10,11,12,13", "8,10,11,13", "9,12", 6, 2, 1, 100.0 / 3);
                checkScope(service, c, "16,18,14,17,15,19", "16,14,17", "18,15,19", 6, 3, 1, 50.0);
                checkScope(service, "空课程", "", "", "", 0, 0, 0, 0.0);
                check(DeadlineRules.state(loaded.get(0), NOW) == DeadlineRules.State.OVERDUE, "T-1 minute");
                check(DeadlineRules.state(loaded.get(10), NOW) == DeadlineRules.State.DUE_SOON, "T");
                check(DeadlineRules.state(loaded.get(2), NOW) == DeadlineRules.State.DUE_SOON, "T+48 hours");
                check(DeadlineRules.state(loaded.get(3), NOW) == DeadlineRules.State.UPCOMING, "T+48 hours+1 minute");
                check(DeadlineRules.state(loaded.get(7), NOW) == DeadlineRules.State.COMPLETED, "completed past work");
            }
        } finally {
            clean(dir);
        }
    }

    private static Assignment acceptanceItem(int order, String course, long minutes, Assignment.Priority priority, boolean done) {
        return new Assignment(new UUID(0, order + 1).toString(), course, "验收作业 " + order,
                NOW.plus(Duration.ofMinutes(minutes)), priority, done, order);
    }

    private static void checkScope(TaskService service, String course, String all, String unfinished, String completed,
                                   int total, int done, int overdue, double rate) {
        checkOrder(service, course, TaskService.Filter.ALL, all);
        checkOrder(service, course, TaskService.Filter.UNFINISHED, unfinished);
        checkOrder(service, course, TaskService.Filter.COMPLETED, completed);
        TaskService.Summary summary = service.summary(course, NOW);
        check(summary.total == total && summary.completed == done && summary.unfinished == total - done
                && summary.overdue == overdue && Math.abs(summary.rate - rate) < 0.00001, "summary for " + course);
    }

    private static void checkOrder(TaskService service, String course, TaskService.Filter filter, String expected) {
        String actual = service.visible(course, filter).stream().map(a -> Long.toString(a.creationOrder))
                .collect(java.util.stream.Collectors.joining(","));
        check(actual.equals(expected), "acceptance order for " + course + "/" + filter + ": " + actual);
    }

    private static void badFilesAndLock()throws Exception{
        Path dir=Files.createTempDirectory("tasktrack-test-errors-");Path path=dir.resolve("data.properties");
        try{
            byte[] invalid="version=99\ncount=0\n".getBytes(StandardCharsets.UTF_8);Files.write(path,invalid);
            try(FileStore store=new FileStore(path)){
                failure(IOException.class,store::load,"reject unsupported version");
                check(Arrays.equals(invalid,Files.readAllBytes(path)),"corrupt file left unchanged");
                failure(IOException.class,()->{try(FileStore ignored=new FileStore(path)){}},"second writer blocked");
            }
            Files.write(path,"version=1\ncount=1\n".getBytes(StandardCharsets.UTF_8));
            try(FileStore store=new FileStore(path)){failure(IOException.class,store::load,"reject missing fields");}
            Files.write(path,"\\uQQQQ".getBytes(StandardCharsets.UTF_8));
            try(FileStore store=new FileStore(path)){failure(IOException.class,store::load,"reject malformed property encoding");}
            Files.write(path,"version=1\ncount=0\ntask.0.id=unexpected\n".getBytes(StandardCharsets.UTF_8));
            try(FileStore store=new FileStore(path)){failure(IOException.class,store::load,"reject inconsistent record count");}
            Files.delete(path);
            try(FileStore store=new FileStore(path)){
                Assignment one=item(NOW,Assignment.Priority.LOW,false,0);
                failure(IllegalArgumentException.class,()->store.save(Arrays.asList(one,one)),"reject duplicate identity");
                Assignment two=new Assignment(UUID.randomUUID().toString(),"course","title",NOW,Assignment.Priority.LOW,false,0);
                failure(IllegalArgumentException.class,()->store.save(Arrays.asList(one,two)),"reject duplicate creation order");
            }
        }finally{clean(dir);}
    }
    private static void failureRollback()throws Exception{
        Path dir=Files.createTempDirectory("tasktrack-test-rollback-");Path path=dir.resolve("data.properties");
        try{
            try(FileStore store=new FileStore(path)){
                TaskService service=new TaskService(store);Assignment first=service.add("课程","保留的作业",NOW,Assignment.Priority.MEDIUM);
                byte[] before=Files.readAllBytes(path);store.close();
                failure(IOException.class,()->service.edit(first.id,"课程","失败修改",NOW,Assignment.Priority.LOW),"failed save surfaces error");
                check(service.all().get(0).title.equals("保留的作业"),"failed save does not change in-memory dataset");
                check(Arrays.equals(before,Files.readAllBytes(path)),"failed save preserves file bytes");
                failure(IOException.class,()->service.add("新课","失败添加",NOW,Assignment.Priority.HIGH),"failed add rejected");
                check(service.all().size()==1,"failed add leaves no phantom row");
            }
            Path original=dir.resolve("backup.properties");Files.move(path,original);Files.createDirectory(path);
            try(FileStore store=new FileStore(path)){
                failure(IOException.class,()->store.save(Collections.emptyList()),"atomic replace error surfaced");
                check(Files.size(original)>0&&Files.isDirectory(path),"replacement failure preserves existing destination");
            }
        }finally{clean(dir);}
    }
    private static void performance()throws Exception{
        Path dir=Files.createTempDirectory("tasktrack-test-capacity-");
        try(FileStore store=new FileStore(dir.resolve("data.properties"))){
            List<Assignment> records=new ArrayList<>();for(int i=0;i<200;i++)records.add(new Assignment(UUID.randomUUID().toString(),"课程"+(i%3),"作业"+i,NOW.plusSeconds((i-50)*3600L),Assignment.Priority.values()[i%3],i%4==0,i));
            store.save(records);TaskService service=new TaskService(store);check(service.all().size()==200,"200-record load");
            long start=System.nanoTime();for(int i=0;i<100;i++){service.visible(null,TaskService.Filter.UNFINISHED);service.summary(null,NOW);}double ms=(System.nanoTime()-start)/1_000_000.0;
            check(service.summary(null,NOW).total==200,"200-record query correctness");
            System.out.printf(Locale.ROOT,"MEASURED: 100 paired 200-record sort/summary queries %.2f ms (core only; not GUI/startup acceptance).%n",ms);
        }finally{clean(dir);}
    }
}
