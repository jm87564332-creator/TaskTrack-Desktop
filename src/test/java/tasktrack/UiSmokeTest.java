package tasktrack;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.WindowEvent;
import java.nio.file.*;
import java.time.*;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicReference;

/** Builds real Swing views without asking people to fill forms or altering their files. */
public final class UiSmokeTest {
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("tasktrack-test-ui-");
        try{
            SwingUtilities.invokeAndWait(()->{
                FileStore store=null;TaskTrackApp app=null;
                try{
                    TaskTrackApp.fonts();Instant now=Instant.parse("2026-10-30T10:00:00Z");
                    store=new FileStore(dir.resolve("data.properties"));TaskService service=new TaskService(store);
                    Assignment a=service.add("软件工程","报告",now.plusSeconds(3600),Assignment.Priority.HIGH);
                    Assignment b=service.add("数据库","实验",now.plusSeconds(3600*30),Assignment.Priority.LOW);
                    AtomicReference<Instant> time = new AtomicReference<>(now);
                    app=new TaskTrackApp(service,store,new TestClock(time, ZoneId.of("Asia/Shanghai")));
                    check(app.model.getRowCount()==2,"initial rows");check(app.cards.getComponentCount()==4,"two widget cards");
                    app.course.setSelectedIndex(2);check(app.model.getRowCount()==1,"course filter");
                    service.delete(a.id);app.refresh();check(app.course.getSelectedIndex()==0,"deleted course resets to all");
                    service.complete(b.id,true);app.refresh();check(app.model.getRowCount()==0,"complete removes unfinished row");
                    check(app.progress.getValue()==100,"completed summary");
                    app.filter.setSelectedIndex(2);check(app.model.getRowCount()==1,"completed filter");
                    check(app.cards.getComponentCount()==3,"widget empty state");
                    service.complete(b.id,false);app.refresh();check(app.progress.getValue()==0,"reopen updates summary");
                    check(app.cards.getComponentCount()==2,"reopen restores widget card");
                    app.filter.setSelectedIndex(0);
                    app.table.setRowSelectionInterval(0, 0);
                    ComboBoxModel<TaskTrackApp.CourseChoice> courses = app.course.getModel();
                    JPanel card = (JPanel) app.cards.getComponent(0);
                    BorderLayout cardLayout = (BorderLayout) card.getLayout();
                    JButton complete = (JButton) cardLayout.getLayoutComponent(BorderLayout.SOUTH);
                    JPanel cardDetails = (JPanel) cardLayout.getLayoutComponent(BorderLayout.CENTER);
                    JProgressBar remaining = (JProgressBar) cardDetails.getComponent(2);
                    check(remaining.getValue() == 625, "30 hours remaining before tick");
                    time.set(b.due);
                    app.dispatchEvent(new WindowEvent(app, WindowEvent.WINDOW_ACTIVATED));
                    check(app.model.getValueAt(0, 4).equals("48小时内截止") && remaining.getValue() == 0,
                            "reactivating the main window immediately refreshes the exact deadline");
                    time.set(b.due.plusSeconds(1));
                    app.widget.dispatchEvent(new WindowEvent(app.widget, WindowEvent.WINDOW_ACTIVATED));
                    check(app.model.getValueAt(0, 4).equals("已逾期"),
                            "reactivating the countdown immediately updates both views");
                    time.set(b.due.plusSeconds(60));
                    app.timer.getActionListeners()[0].actionPerformed(new ActionEvent(app.timer, 0, "test tick"));
                    check(app.course.getModel() == courses, "time refresh preserves course choices");
                    check(app.cards.getComponent(0) == card && complete.getParent() == card,
                            "time refresh preserves focused controls");
                    check(app.table.getSelectedRow() == 0, "time refresh preserves row selection");
                    check(app.model.getValueAt(0, 4).equals("已逾期") && app.stats.getText().contains("逾期 1"),
                            "time refresh updates overdue label and summary");
                    check(remaining.getValue() == 0 && ((JLabel) cardDetails.getComponent(0)).getText().equals("已逾期 1分"),
                            "time refresh updates countdown and bar");
                    complete.doClick();
                    check(app.model.getRowCount() == 0 && app.stats.getText().contains("逾期 0")
                            && app.cards.getComponentCount() == 3, "preserved button completes the same task");

                    String courseName = String.join("", java.util.Collections.nCopies(49, "课程"));
                    String longTitle = "<html>" + String.join("", java.util.Collections.nCopies(94, "作业")) + "&结束";
                    service.add(courseName, longTitle, time.get().plusSeconds(1800), Assignment.Priority.MEDIUM);
                    app.refresh();
                    JLabel courseCell = (JLabel) app.table.prepareRenderer(app.table.getCellRenderer(0, 0), 0, 0);
                    check(courseCell.getToolTipText().replace("<br>", "").equals("<html>" + courseName + "</html>"),
                            "table tooltip retains the complete course name");
                    JLabel titleCell = (JLabel) app.table.prepareRenderer(app.table.getCellRenderer(0, 1), 0, 1);
                    JPanel currentCard = (JPanel) app.cards.getComponent(0);
                    JLabel cardTitle = (JLabel) ((BorderLayout) currentCard.getLayout()).getLayoutComponent(BorderLayout.NORTH);
                    for (JLabel label : new JLabel[]{titleCell, cardTitle}) {
                        check(label.getText().equals(longTitle) && label.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey) == null,
                                "title remains plain text in both views");
                        String tip = label.getToolTipText();
                        check(tip.contains("<br>") && tip.replace("<br>", "").equals(
                                "<html>&lt;html&gt;" + longTitle.substring(6).replace("&", "&amp;") + "</html>"),
                                "long title tooltip wraps without losing text");
                    }
                    AssignmentEntryUiCheck.run(app, service, store);
                    checkDemoRecovery(now);
                }catch(Exception error){throw new RuntimeException(error);}
                finally{if(app!=null){app.timer.stop();app.widget.dispose();app.dispose();}if(store!=null)try{store.close();}catch(Exception ignored){}}
            });
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(dir)){for(Path p:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.delete(p);}}
        System.out.println("PASS UI smoke: filters, completion/reopen, activation refresh, timer refresh and long text tooltips.");
    }
    private static void checkDemoRecovery(Instant start) throws Exception {
        Path first = DemoSession.newFile();
        Path second = DemoSession.newFile();
        check(!first.getParent().equals(second.getParent()), "independent demo folders");
        AtomicReference<Instant> time = new AtomicReference<>(start);
        String firstId;
        try (FileStore store = new FileStore(first)) {
            TaskService tasks = new TaskService(store);
            DemoSession.seed(tasks, start);
            firstId = tasks.visible(null, TaskService.Filter.UNFINISHED).get(0).id;
            TaskTrackApp demo = new TaskTrackApp(tasks, store, new TestClock(time, ZoneId.of("Asia/Shanghai")));
            try {
                check(demo.model.getRowCount() == 4, "four demo assignments");
                for (int i = 0; i < demo.course.getItemCount(); i++) {
                    if ("数据库".equals(demo.course.getItemAt(i).value)) demo.course.setSelectedIndex(i);
                }
                check(demo.model.getRowCount() == 2, "two database assignments");
                check(cardTitles(demo).equals(java.util.Arrays.asList("实验一 · 索引分析", "实验二 · 查询计划", "迭代评审")),
                        "course filter preserves the global top three in deadline order");
                JPanel card = (JPanel) demo.cards.getComponent(0);
                JButton done = (JButton) ((BorderLayout) card.getLayout()).getLayoutComponent(BorderLayout.SOUTH);
                done.doClick(0);
                check(cardTitles(demo).equals(java.util.Arrays.asList("实验二 · 查询计划", "迭代评审", "练习集")),
                        "completing the first assignment brings the fourth into view");
                check(demo.progress.getValue() == 50 && demo.model.getRowCount() == 1, "one out of two complete");
                demo.filter.setSelectedIndex(TaskService.Filter.COMPLETED.ordinal());
                check(demo.model.getRowCount() == 1 && demo.model.rows.get(0).id.equals(firstId)
                        && demo.progress.getValue() == 50, "completed filter retains denominator and correct ID");
                try (FileStore other = new FileStore(second)) {
                    TaskService fresh = new TaskService(other);
                    DemoSession.seed(fresh, start);
                    check(fresh.all().size() == 4 && fresh.summary(null, start).completed == 0,
                            "a second demo starts with zero completed tasks");
                }
                // Advance only the injected clock. The active course and completion must survive the gap.
                time.set(start.plus(Duration.ofHours(31)));
                demo.widget.dispatchEvent(new WindowEvent(demo.widget, WindowEvent.WINDOW_ACTIVATED));
                check(demo.stats.getText().contains("逾期 1") && demo.progress.getValue() == 50
                        && demo.model.getValueAt(0, 4).equals("已完成"), "only the unfinished task becomes overdue");
                demo.table.setRowSelectionInterval(0, 0);
                AssignmentEntryUiCheck.act(demo, "完成 / 撤销");
                demo.filter.setSelectedIndex(TaskService.Filter.UNFINISHED.ordinal());
                check(demo.model.getRowCount() == 2 && demo.progress.getValue() == 0
                        && demo.stats.getText().contains("逾期 2"), "undo restores both overdue assignments");
                time.set(start);
                demo.dispatchEvent(new WindowEvent(demo, WindowEvent.WINDOW_ACTIVATED));
                check(demo.stats.getText().contains("逾期 1")
                        && demo.model.getValueAt(1, 4).equals("48小时内截止"), "clock correction recomputes urgency");
            } finally {
                demo.timer.stop();
                demo.widget.dispose();
                demo.dispose();
            }
        }
        try (FileStore reopened = new FileStore(first)) {
            TaskService restored = new TaskService(reopened);
            check(restored.all().size() == 4 && restored.summary(null, start).completed == 0
                    && restored.visible(null, TaskService.Filter.UNFINISHED).get(0).id.equals(firstId),
                    "undo and original assignment ID survive a disk reload");
        }
        System.out.println("PASS isolated demos, cross-course widget, completion, 31-hour clock jump, correction and undo after reload.");
    }

    private static java.util.List<String> cardTitles(TaskTrackApp app) {
        java.util.List<String> titles = new java.util.ArrayList<>();
        for (java.awt.Component child : app.cards.getComponents()) {
            if (child instanceof JPanel) {
                JPanel card = (JPanel) child;
                JLabel title = (JLabel) ((BorderLayout) card.getLayout()).getLayoutComponent(BorderLayout.NORTH);
                titles.add(title.getText());
            }
        }
        return titles;
    }

    private static final class TestClock extends Clock {
        private final AtomicReference<Instant> time;
        private final ZoneId zone;

        TestClock(AtomicReference<Instant> time, ZoneId zone) {
            this.time = time;
            this.zone = zone;
        }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId newZone) { return new TestClock(time, newZone); }
        @Override public Instant instant() { return time.get(); }
    }
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
