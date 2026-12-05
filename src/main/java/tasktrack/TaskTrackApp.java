package tasktrack;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/** Java 8 desktop prototype: explicit manual input, no school credentials or network. */
public final class TaskTrackApp extends JFrame {
    private final TaskService service;
    private final Clock clock;
    private final ZoneId zone;
    private final FileStore store;
    final JComboBox<CourseChoice> course = new JComboBox<>();
    final JComboBox<String> filter = new JComboBox<>(new String[]{"未完成", "全部状态", "已完成"});
    final JLabel stats = new JLabel();
    final TaskTable model = new TaskTable();
    final JTable table = new JTable(model);
    final JLabel status = new JLabel(" ");
    final JProgressBar progress = new JProgressBar(0, 100);
    final JDialog widget;
    final JPanel cards = new JPanel();
    final javax.swing.Timer timer;
    private SortedSet<String> courseNames = Collections.emptySortedSet();
    private List<CountdownCard> countdownCards = Collections.emptyList();
    private boolean refreshing;
    private String flash = "就绪";

    public TaskTrackApp(TaskService service, FileStore store, Clock clock) {
        super("TaskTrack · 作业与截止日期管理");
        this.service = service; this.store = store; this.clock = clock; this.zone = clock.getZone();
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(900, 560));
        JPanel content = new JPanel(new BorderLayout(12, 16));
        content.setBorder(new EmptyBorder(22, 24, 18, 24)); content.setBackground(new Color(244, 247, 252));
        JPanel header = new JPanel(new BorderLayout(0, 12)); header.setOpaque(false);
        JLabel title = new JLabel("TaskTrack  /  作业列表"); title.setFont(new Font("Microsoft YaHei", Font.BOLD, 25));
        header.add(title, BorderLayout.NORTH);
        JPanel selectors = new JPanel(new FlowLayout(FlowLayout.LEFT, 9, 0)); selectors.setOpaque(false);
        selectors.add(new JLabel("课程")); selectors.add(course); selectors.add(new JLabel("状态")); selectors.add(filter);
        selectors.add(button("＋ 添加", () -> edit(null)));
        selectors.add(button("编辑所选", () -> selected(a -> edit(a))));
        selectors.add(button("完成 / 撤销", () -> selected(a -> mutate(() -> service.complete(a.id, !a.completed)))));
        selectors.add(button("删除", () -> selected(a -> {
            if (JOptionPane.showConfirmDialog(this, "删除“" + a.title + "”？", "确认删除", JOptionPane.YES_NO_OPTION)
                    == JOptionPane.YES_OPTION) mutate(() -> service.delete(a.id));
        })));
        selectors.add(button("桌面倒计时", this::showWidget));
        header.add(selectors, BorderLayout.CENTER); header.add(stats, BorderLayout.SOUTH); content.add(header, BorderLayout.NORTH);
        table.setRowHeight(36); table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true); table.setAutoCreateRowSorter(false);
        table.getTableHeader().setReorderingAllowed(false);
        table.getAccessibleContext().setAccessibleName("作业列表，按截止日期、优先级和创建顺序排列");
        int[] widths = {120, 220, 150, 65, 125, 155};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        DefaultTableCellRenderer recordText = new DefaultTableCellRenderer() {
            @Override protected void setValue(Object value) {
                super.setValue(value);
                setToolTipText(wrappedTooltip(getText()));
            }
        };
        recordText.putClientProperty("html.disable", Boolean.TRUE);
        table.getColumnModel().getColumn(0).setCellRenderer(recordText);
        table.getColumnModel().getColumn(1).setCellRenderer(recordText);
        content.add(new JScrollPane(table), BorderLayout.CENTER);
        JPanel footer = new JPanel(new BorderLayout(0, 8)); footer.setOpaque(false);
        progress.setStringPainted(true); footer.add(progress, BorderLayout.NORTH); footer.add(status, BorderLayout.CENTER);
        JLabel path = new JLabel("本地数据：" + service.dataPath() + "  |  时区：" + zone);
        path.setFont(path.getFont().deriveFont(11f)); footer.add(path, BorderLayout.SOUTH); content.add(footer, BorderLayout.SOUTH);
        setContentPane(content); setSize(1120, 610); setLocationRelativeTo(null);
        widget = new JDialog(this, "TaskTrack · 桌面截止提醒", false);
        widget.setDefaultCloseOperation(HIDE_ON_CLOSE); widget.setAlwaysOnTop(true); widget.setSize(445, 810);
        JPanel widgetRoot = new JPanel(new BorderLayout(0, 12)); widgetRoot.setBackground(new Color(19, 25, 37));
        widgetRoot.setBorder(new EmptyBorder(18, 18, 16, 18));
        JPanel toolbar = new JPanel(new BorderLayout()); toolbar.setOpaque(false);
        JLabel widgetTitle = white("DEADLINE / 最近三项", 19); toolbar.add(widgetTitle, BorderLayout.WEST);
        JToggleButton pin = new JToggleButton("已置顶", true);
        pin.addActionListener(e -> { widget.setAlwaysOnTop(pin.isSelected()); pin.setText(pin.isSelected() ? "已置顶" : "未置顶"); });
        toolbar.add(pin, BorderLayout.EAST); widgetRoot.add(toolbar, BorderLayout.NORTH);
        cards.setOpaque(false); cards.setLayout(new BoxLayout(cards, BoxLayout.Y_AXIS));
        JScrollPane scroll = new JScrollPane(cards); scroll.setBorder(null); scroll.getViewport().setBackground(new Color(19,25,37));
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER); widgetRoot.add(scroll, BorderLayout.CENTER);
        JPanel widgetBottom = new JPanel(new BorderLayout(0, 9)); widgetBottom.setOpaque(false);
        JButton back = button("打开作业列表", () -> { setVisible(true); setState(NORMAL); toFront(); });
        widgetBottom.add(back, BorderLayout.NORTH);
        widgetBottom.add(white("48小时剩余时间条 · 关闭应用后不提醒", 11), BorderLayout.SOUTH);
        widgetRoot.add(widgetBottom, BorderLayout.SOUTH); widget.setContentPane(widgetRoot);
        widget.setLocation(getX() + 40, getY() + 20);
        course.addActionListener(e -> refresh());
        filter.addActionListener(e -> refresh());
        timer = new javax.swing.Timer(60000, e -> {
            try { refresh(); } catch (RuntimeException error) { showError("刷新失败，请检查电脑时间并重新启动。"); }
        });
        timer.start();
        WindowAdapter activationRefresh = new WindowAdapter() {
            @Override public void windowActivated(WindowEvent e) { refresh(); }
        };
        addWindowListener(activationRefresh);
        widget.addWindowListener(activationRefresh);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { timer.stop(); widget.dispose(); try { store.close(); } catch (IOException ignored) {} }
        });
        getRootPane().registerKeyboardAction(e -> edit(null), KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        refresh();
    }

    static void fonts() {
        Font font = new Font("Microsoft YaHei", Font.PLAIN, 13);
        for (Object key : UIManager.getDefaults().keySet())
            if (UIManager.get(key) instanceof javax.swing.plaf.FontUIResource)
                UIManager.put(key, new javax.swing.plaf.FontUIResource(font));
    }

    static JButton button(String text, Runnable runnable) {
        JButton result = new JButton(text); result.addActionListener(e -> runnable.run()); return result;
    }
    static JLabel white(String text, int size) {
        JLabel label = new JLabel(text); label.setForeground(new Color(238,242,249));
        label.setFont(new Font("Microsoft YaHei", Font.PLAIN, size)); return label;
    }
    private static String wrappedTooltip(String text) {
        StringBuilder tooltip = new StringBuilder("<html>");
        int start = 0;
        while (start < text.length()) {
            if (start > 0) tooltip.append("<br>");
            int count = Math.min(32, text.codePointCount(start, text.length()));
            int end = text.offsetByCodePoints(start, count);
            tooltip.append(text.substring(start, end).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
            start = end;
        }
        return tooltip.append("</html>").toString();
    }
    interface Change { void run() throws IOException; }
    private void showWidget() { refresh(); widget.setVisible(true); widget.toFront(); }
    private void mutate(Change action) {
        try { action.run(); flash = "已保存"; refresh(); }
        catch (IOException | IllegalArgumentException error) { showError(error.getMessage()); }
    }
    private void showError(String message) {
        flash = "操作未保存；原记录保留。"; status.setText(flash);
        JOptionPane.showMessageDialog(this, message, "TaskTrack", JOptionPane.ERROR_MESSAGE);
    }
    private void selected(java.util.function.Consumer<Assignment> action) {
        int row = table.getSelectedRow();
        if (row < 0) { flash = "请先在列表中选择一项作业。"; refresh(); return; }
        action.accept(model.rows.get(row));
    }

    private String selectedCourse() {
        CourseChoice choice = (CourseChoice) course.getSelectedItem();
        return choice == null ? null : choice.value;
    }

    void refresh() {
        if (refreshing) return;
        String selectedId = table.getSelectedRow() >= 0 && table.getSelectedRow() < model.rows.size()
                ? model.rows.get(table.getSelectedRow()).id : null;
        refresh(selectedCourse(), selectedId);
    }

    private void refresh(String requestedCourse, String selectedId) {
        Instant now = clock.instant();
        SortedSet<String> names = service.courses();
        if (course.getItemCount() == 0 || !names.equals(courseNames) || !Objects.equals(requestedCourse, selectedCourse())) {
            refreshing = true;
            try {
                DefaultComboBoxModel<CourseChoice> choices = new DefaultComboBoxModel<>();
                choices.addElement(new CourseChoice(null));
                for (String name : names) {
                    CourseChoice option = new CourseChoice(name);
                    choices.addElement(option);
                    if (name.equals(requestedCourse)) choices.setSelectedItem(option);
                }
                course.setModel(choices);
                courseNames = names;
            } finally { refreshing = false; }
        }
        String scope = selectedCourse();
        TaskService.Filter statusFilter = TaskService.Filter.values()[Math.max(0, filter.getSelectedIndex())];
        model.rows = service.visible(scope, statusFilter); model.now = now; model.fireTableDataChanged();
        if (selectedId != null) for (int i=0;i<model.rows.size();i++) if (model.rows.get(i).id.equals(selectedId)) table.setRowSelectionInterval(i,i);
        TaskService.Summary summary = service.summary(scope, now);
        stats.setText(String.format(Locale.ROOT, "课程范围统计：总计 %d    已完成 %d    未完成 %d    逾期 %d    完成率 %.1f%%",
                summary.total,summary.completed,summary.unfinished,summary.overdue,summary.rate));
        progress.setValue((int)Math.round(summary.rate)); progress.setString(String.format(Locale.ROOT,"完成率 %.1f%%（不受状态筛选影响）", summary.rate));
        status.setText(flash + "  |  当前列表 " + model.rows.size() + " 项  |  自动刷新：" + Assignment.DATE.format(now.atZone(zone)));
        List<Assignment> urgent = service.visible(null, TaskService.Filter.UNFINISHED);
        refreshCards(urgent.subList(0, Math.min(3, urgent.size())), now);
    }

    private void revealAdded(Assignment added) {
        String scope = selectedCourse() == null ? null : added.course;
        if (filter.getSelectedIndex() == TaskService.Filter.COMPLETED.ordinal()) {
            refreshing = true;
            try { filter.setSelectedIndex(TaskService.Filter.UNFINISHED.ordinal()); }
            finally { refreshing = false; }
        }
        refresh(scope, added.id);
        int row = table.getSelectedRow();
        if (row >= 0) table.scrollRectToVisible(table.getCellRect(row, 0, true));
    }

    private void refreshCards(List<Assignment> urgent, Instant now) {
        boolean sameCards = cards.getComponentCount() > 0 && countdownCards.size() == urgent.size();
        for (int i = 0; sameCards && i < urgent.size(); i++) {
            sameCards = countdownCards.get(i).assignment == urgent.get(i);
        }
        if (!sameCards) {
            cards.removeAll();
            countdownCards = new ArrayList<>();
            if (urgent.isEmpty()) {
                cards.add(white("没有未完成作业。", 18));
                cards.add(Box.createVerticalStrut(12));
                cards.add(white("在主界面添加，或查看已完成记录。", 12));
            }
            for (Assignment assignment : urgent) {
                CountdownCard card = new CountdownCard(assignment);
                countdownCards.add(card);
                cards.add(card);
                cards.add(Box.createVerticalStrut(12));
            }
            cards.revalidate();
            cards.repaint();
        }
        for (CountdownCard card : countdownCards) card.refreshTime(now);
    }

    private final class CountdownCard extends JPanel {
        private final Assignment assignment;
        private final JLabel countdown = white("", 24);
        private final JLabel state = white("", 12);
        private final JProgressBar bar = new JProgressBar(0, 1000);

        CountdownCard(Assignment assignment) {
            super(new BorderLayout(0, 9));
            this.assignment = assignment;
            setBackground(new Color(32, 41, 57));
            setBorder(new EmptyBorder(14, 14, 14, 14));
            setPreferredSize(new Dimension(380, 190));
            setMaximumSize(new Dimension(2000, 190));
            setMinimumSize(new Dimension(250, 190));
            JLabel name = white("", 17);
            name.putClientProperty("html.disable", Boolean.TRUE);
            name.setText(assignment.title);
            name.setToolTipText(wrappedTooltip(assignment.title));
            add(name, BorderLayout.NORTH);
            JPanel middle = new JPanel();
            middle.setOpaque(false);
            middle.setLayout(new BoxLayout(middle, BoxLayout.Y_AXIS));
            middle.add(countdown);
            middle.add(Box.createVerticalStrut(7));
            bar.setPreferredSize(new Dimension(320, 12));
            bar.setMaximumSize(new Dimension(2000, 12));
            bar.setAlignmentX(Component.LEFT_ALIGNMENT);
            bar.getAccessibleContext().setAccessibleName("48小时剩余时间条，不代表作业完成进度");
            middle.add(bar);
            middle.add(state);
            middle.add(white("DEADLINE  |  " + Assignment.DATE.format(assignment.due.atZone(zone)), 12));
            add(middle, BorderLayout.CENTER);
            add(button("标记完成", () -> mutate(() -> service.complete(assignment.id, true))), BorderLayout.SOUTH);
        }

        void refreshTime(Instant now) {
            Color color = urgencyColor(assignment, now);
            countdown.setText(DeadlineRules.remaining(assignment, now));
            countdown.setForeground(color);
            bar.setValue((int) (DeadlineRules.remainingFraction(assignment, now) * 1000));
            bar.setForeground(color);
            state.setText(assignment.course + " · " + DeadlineRules.label(DeadlineRules.state(assignment, now)));
        }
    }

    private static Color urgencyColor(Assignment a, Instant now) {
        if (a.due.isBefore(now)) return new Color(255,108,127);
        if (Duration.between(now,a.due).compareTo(Duration.ofHours(24))<=0) return new Color(255,133,91);
        if (DeadlineRules.state(a,now)==DeadlineRules.State.DUE_SOON) return new Color(248,194,80);
        return new Color(103,164,250);
    }

    private void edit(Assignment a) {
        JTextField title = new JTextField(a == null ? "" : a.title, 25);
        JComboBox<String> courseField = new JComboBox<>(service.courses().toArray(new String[0]));
        courseField.setEditable(true);
        courseField.setPrototypeDisplayValue("课程名称或新课程");
        String initialCourse = a == null ? selectedCourse() : a.course;
        courseField.setSelectedItem(initialCourse == null ? "" : initialCourse);
        JTextField due = new JTextField(Assignment.DATE.format((a==null?clock.instant().plus(Duration.ofDays(1)):a.due).atZone(zone)));
        JComboBox<Assignment.Priority> priority = new JComboBox<>(Assignment.Priority.values()); priority.setSelectedItem(a==null?Assignment.Priority.MEDIUM:a.priority);
        JPanel form = new JPanel(new GridLayout(0,1,3,5));
        addField(form, "课程（可选择或输入，1–100字）", courseField);
        addField(form, "作业名称（1–200字）", title);
        addField(form, "截止时间 yyyy-MM-dd HH:mm  /  " + zone, due);
        addField(form, "优先级 HIGH / MEDIUM / LOW", priority);
        while (JOptionPane.showConfirmDialog(this,form,a==null?"添加作业":"编辑作业",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION) {
            try {
                Instant deadline = Assignment.parseDate(due.getText(),zone);
                Assignment.Priority rank = (Assignment.Priority)priority.getSelectedItem();
                String courseName = Objects.toString(courseField.getEditor().getItem(), "");
                if (a == null) {
                    Assignment added = service.add(courseName, title.getText(), deadline, rank);
                    flash = "已保存";
                    revealAdded(added);
                } else {
                    service.edit(a.id, courseName, title.getText(), deadline, rank);
                    flash = "已保存";
                    refresh();
                }
                return;
            } catch (RuntimeException | IOException error) {
                JOptionPane.showMessageDialog(this,"未保存。请检查课程、名称、日期格式或数据目录权限。\n"+error.getMessage(),"保存失败",JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static void addField(JPanel form, String caption, JComponent field) {
        JLabel label = new JLabel(caption);
        label.setLabelFor(field);
        form.add(label);
        form.add(field);
    }

    static final class CourseChoice {
        final String value;CourseChoice(String value){this.value=value;}
        @Override public String toString(){return value==null?"全部课程":value;}
    }
    final class TaskTable extends AbstractTableModel {
        List<Assignment> rows = new ArrayList<>(); Instant now;
        String[] columns = {"课程","作业名称","截止时间","优先级","状态","剩余 / 逾期时间"};
        public int getRowCount(){return rows.size();}public int getColumnCount(){return columns.length;}
        public String getColumnName(int c){return columns[c];}
        public Object getValueAt(int row,int col){Assignment a=rows.get(row);switch(col){case 0:return a.course;case 1:return a.title;case 2:return Assignment.DATE.format(a.due.atZone(zone));case 3:return a.priority;case 4:return DeadlineRules.label(DeadlineRules.state(a,now));default:return DeadlineRules.remaining(a,now);}}
    }

    static void layoutTree(Container c) { c.doLayout();for(Component child:c.getComponents())if(child instanceof Container)layoutTree((Container)child); }
    static void image(Component component,Path path)throws IOException {
        layoutTree((Container)component);BufferedImage image=new BufferedImage(component.getWidth(),component.getHeight(),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();component.printAll(g);g.dispose();ImageIO.write(image,"png",path.toFile());
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(()->{
            FileStore opened=null;
            try {
                fonts();
                boolean render=args.length==2&&"--render".equals(args[0]);
                boolean demo = args.length == 1 && "--demo".equals(args[0]);
                if(args.length>0&&!render&&!demo)throw new IllegalArgumentException("Usage: java -jar TaskTrack.jar [--demo | --render OUTPUT_DIR]");
                Path path=demo ? DemoSession.newFile() : render?Files.createTempDirectory("tasktrack-preview-").resolve("assignments.properties"):
                        Paths.get(System.getProperty("user.home"),"TaskTrack","assignments.properties");
                opened=new FileStore(path);TaskService service=new TaskService(opened);
                Clock clock=render?Clock.fixed(Instant.parse("2026-10-30T10:00:00Z"),ZoneId.of("Asia/Shanghai")):Clock.systemDefaultZone();
                if(render){service.add("软件工程","Task3 设计文档（示例）",clock.instant().plus(Duration.ofHours(5)),Assignment.Priority.HIGH);service.add("程序设计","Assignment 02（示例）",clock.instant().plus(Duration.ofHours(30)),Assignment.Priority.MEDIUM);service.add("数据库","实验报告（示例）",clock.instant().plus(Duration.ofDays(4)),Assignment.Priority.LOW);}
                if (demo) DemoSession.seed(service, clock.instant());
                TaskTrackApp app=new TaskTrackApp(service,opened,clock);
                if (demo) app.setTitle("TaskTrack · 演示模式（临时示例数据）");
                if(render){Path out=Paths.get(args[1]);Files.createDirectories(out);app.setTitle("TaskTrack — 演示数据，非真实用户记录");app.getContentPane().setSize(1120,580);app.widget.getContentPane().setSize(445,780);image(app.getContentPane(),out.resolve("main.png"));image(app.widget.getContentPane(),out.resolve("widget.png"));app.timer.stop();app.widget.dispose();app.dispose();opened.close();Files.delete(path);Files.delete(path.resolveSibling(path.getFileName()+".lock"));Files.delete(path.getParent());System.out.println("Rendered sample UI only");}
                else app.setVisible(true);
            } catch(Exception error){if(opened!=null)try{opened.close();}catch(IOException ignored){}JOptionPane.showMessageDialog(null,"无法启动。未修改原数据。\n"+error.getMessage(),"TaskTrack",JOptionPane.ERROR_MESSAGE);}
        });
    }
}
