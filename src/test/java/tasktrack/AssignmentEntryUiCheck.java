package tasktrack;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Drive the same modal forms and toolbar actions used on the desktop. Run on the EDT. */
final class AssignmentEntryUiCheck {
    static void run(TaskTrackApp app, TaskService service, FileStore store) throws Exception {
        String known = "数据库", other = "交互设计", title = "课堂笔记";
        int start = service.all().size();
        app.course.setSelectedIndex(0);
        app.filter.setSelectedIndex(TaskService.Filter.ALL.ordinal());
        act(app, "＋ 添加", pane -> {
            JComboBox<?> course = field(pane, "课程", JComboBox.class);
            require("".equals(course.getEditor().getItem()), "All courses starts with a blank course field");
            require(((DefaultComboBoxModel<?>) course.getModel()).getIndexOf(known) >= 0, "saved courses are offered in the list");
            course.setSelectedItem(known);
            field(pane, "作业名称", JTextField.class).setText(title);
            pane.setValue(JOptionPane.OK_OPTION);
        });
        Assignment first = selected(app);
        require(first.course.equals(known) && first.title.equals(title) && app.course.getSelectedIndex() == 0,
                "choose an existing course and keep the All courses view");

        for (int i = 0; i < app.course.getItemCount(); i++)
            if (known.equals(app.course.getItemAt(i).value)) app.course.setSelectedIndex(i);
        app.filter.setSelectedIndex(TaskService.Filter.COMPLETED.ordinal());
        act(app, "＋ 添加", pane -> {
            require(known.equals(field(pane, "课程", JComboBox.class).getEditor().getItem()), "reuse the selected course");
            field(pane, "作业名称", JTextField.class).setText(title);
            pane.setValue(JOptionPane.OK_OPTION);
        });
        Assignment second = selected(app);
        require(second.course.equals(known) && second.title.equals(title) && !second.id.equals(first.id)
                        && app.filter.getSelectedIndex() == TaskService.Filter.UNFINISHED.ordinal(),
                "adding from Completed selects the new unfinished record even with a duplicate title");

        app.filter.setSelectedIndex(TaskService.Filter.ALL.ordinal());
        act(app, "＋ 添加", pane -> {
            JTextField editor = (JTextField) field(pane, "课程", JComboBox.class).getEditor().getEditorComponent();
            editor.setText(other);
            field(pane, "作业名称", JTextField.class).setText(title);
            field(pane, "截止时间", JTextField.class).setText("2026-11-31 18:00");
            pane.setValue(JOptionPane.OK_OPTION);
        }, pane -> {
            require(pane.getMessageType() == JOptionPane.ERROR_MESSAGE, "invalid date shows a validation error");
            require(service.all().size() == start + 2, "invalid date creates no record");
            pane.setValue(JOptionPane.OK_OPTION);
        }, pane -> {
            require(other.equals(field(pane, "课程", JComboBox.class).getEditor().getItem())
                    && title.equals(field(pane, "作业名称", JTextField.class).getText()), "retry preserves typed fields");
            field(pane, "截止时间", JTextField.class).setText("2026-11-30 18:00");
            pane.setValue(JOptionPane.OK_OPTION);
        });
        Assignment third = selected(app);
        require(third.course.equals(other) && other.equals(((TaskTrackApp.CourseChoice) app.course.getSelectedItem()).value)
                && app.filter.getSelectedIndex() == TaskService.Filter.ALL.ordinal(), "follow the newly typed course after saving");

        act(app, "编辑所选", pane -> {
            require(other.equals(field(pane, "课程", JComboBox.class).getEditor().getItem()), "edit preloads the saved course");
            field(pane, "作业名称", JTextField.class).setText("取消的修改");
            pane.setValue(JOptionPane.CANCEL_OPTION);
        });
        List<Assignment> saved = store.load();
        require(saved.size() == start + 3 && saved.stream().anyMatch(a ->
                a.id.equals(third.id) && a.course.equals(other) && a.title.equals(title)), "saved row survives cancelled edit and disk readback");
        System.out.println("PASS assignment entry: course choice and prefill, duplicate-title selection, typed course, date retry, cancel and disk readback.");
    }

    private static Assignment selected(TaskTrackApp app) {
        int row = app.table.getSelectedRow();
        require(row >= 0, "saved assignment must be selected");
        return app.model.rows.get(row);
    }

    private static <T extends JComponent> T field(JOptionPane pane, String caption, Class<T> type) {
        for (Component child : ((JPanel) pane.getMessage()).getComponents()) {
            if (child instanceof JLabel && ((JLabel) child).getText().startsWith(caption))
                return type.cast(((JLabel) child).getLabelFor());
        }
        throw new AssertionError("Missing form field: " + caption);
    }

    @SafeVarargs
    private static void act(TaskTrackApp app, String buttonText, Consumer<JOptionPane>... steps) {
        Deque<Consumer<JOptionPane>> remaining = new ArrayDeque<>(Arrays.asList(steps));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AWTEventListener driver = event -> {
            if (event.getID() != WindowEvent.WINDOW_OPENED) return;
            Window window = ((WindowEvent) event).getWindow();
            if (window.getOwner() != app || !(window instanceof JDialog) || !((JDialog) window).isModal()) return;
            try {
                if (failure.get() != null || remaining.isEmpty()) throw new AssertionError("Unexpected dialog: " + ((JDialog) window).getTitle());
                JOptionPane pane = find(window, JOptionPane.class, p -> true);
                remaining.removeFirst().accept(pane);
            } catch (Throwable problem) {
                failure.compareAndSet(null, problem);
                window.dispose();
            }
        };
        Toolkit toolkit = Toolkit.getDefaultToolkit();
        toolkit.addAWTEventListener(driver, AWTEvent.WINDOW_EVENT_MASK);
        try {
            JButton button = find(app.getContentPane(), JButton.class, b -> buttonText.equals(b.getText()));
            require(button != null, "missing button " + buttonText);
            button.doClick(0);
        } finally { toolkit.removeAWTEventListener(driver); }
        if (failure.get() != null) throw new AssertionError("Dialog check failed", failure.get());
        require(remaining.isEmpty(), "expected dialog did not open");
    }

    private static <T extends Component> T find(Container parent, Class<T> type, Predicate<T> matches) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child) && matches.test(type.cast(child))) return type.cast(child);
            if (child instanceof Container) {
                T found = find((Container) child, type, matches);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
