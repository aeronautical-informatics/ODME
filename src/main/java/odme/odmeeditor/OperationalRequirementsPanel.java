package odme.odmeeditor;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.util.Map;

import static odme.odmeeditor.OperationalScenarioDialog.*;

final class OperationalRequirementsPanel extends JPanel {
    private final OperationalScenarios data;
    private final Runnable changed;
    private final RequirementList model = new RequirementList();
    private final JTable table;
    private final JButton duplicate = new JButton("Duplicate");
    private final JButton delete = new JButton("Delete");
    private final CardLayout cards = new CardLayout();
    private final JPanel details = new JPanel(cards);
    private final JScrollPane scroll;
    private final JTextField id = new JTextField();
    private final JTextField name = new JTextField();
    private final JTextField reviewedBy = new JTextField();
    private final JTextField reviewDate = new JTextField();
    private final JTextArea text = multiline();
    private final JTextArea criterion = multiline();
    private final JTextArea rationale = multiline();
    private final JLabel hint = new JLabel();
    private final OperationalLinks links;
    private final Map<String, JTextComponent> fields = Map.of("name", name, "reviewedBy", reviewedBy,
            "reviewDate", reviewDate, "text", text, "criterion", criterion, "rationale", rationale);
    private final Map<String, JComboBox<String>> choices = Map.of(
            "type", new JComboBox<>(new String[]{"", "Functional", "Performance", "Safety"}),
            "verification", new JComboBox<>(new String[]{"", "Test", "Analysis", "Inspection", "Demonstration"}),
            "status", new JComboBox<>(new String[]{"", "Draft", "Reviewed", "Approved"}));
    private int current = -1;
    private boolean loading;

    OperationalRequirementsPanel(OperationalScenarios data, Runnable changed) {
        super(new BorderLayout());
        this.data = data;
        this.changed = changed;
        links = new OperationalLinks(data, this::edited);
        table = new JTable(model) {
            @Override public void doLayout() {
                super.doLayout();
                for (int i = 0; i < getRowCount(); i++) resizeRow(i);
            }
        };
        scroll = new JScrollPane(form(), JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        details.add(scroll, "form");
        details.add(new JLabel("Choose New to create a requirement.", SwingConstants.CENTER), "empty");
        details.setMinimumSize(new Dimension(400, 180));
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, navigation(), details);
        split.setDividerLocation(270);
        split.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        add(split, BorderLayout.CENTER);
        fields.forEach((key, field) -> onTextChange(field, () -> {
            if (loading || current < 0) return;
            data.requirement(current).put(key, field.getText());
            if (field == text) updateHint();
            edited();
        }));
        choices.forEach((key, choice) -> choice.addActionListener(e -> {
            if (loading || current < 0) return;
            data.requirement(current).put(key, (String) choice.getSelectedItem());
            edited();
        }));
        select(data.requirementCount() == 0 ? -1 : 0);
    }

    private JPanel navigation() {
        var panel = new JPanel(new BorderLayout());
        panel.setMinimumSize(new Dimension(400, 120));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setRowHeight(Math.max(26, table.getRowHeight()));
        int[] widths = {65, 550, 210, 145, 110};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        var wrap = new WrappedText();
        table.getColumnModel().getColumn(1).setCellRenderer(wrap);
        table.getColumnModel().getColumn(2).setCellRenderer(wrap);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (loading || e.getValueIsAdjusting()) return;
            int index = table.getSelectedRow();
            if (index < 0 && current >= 0) table.setRowSelectionInterval(current, current);
            else if (index != current) select(index);
        });
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 6));
        var create = new JButton("New");
        create.addActionListener(e -> append(false));
        duplicate.addActionListener(e -> append(true));
        delete.addActionListener(e -> deleteCurrent());
        actions.add(create);
        actions.add(duplicate);
        actions.add(delete);
        panel.add(actions, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel form() {
        var form = editorForm();
        id.setEditable(false);
        field(form, 0, 0, "ID", id);
        field(form, 0, 2, "Name", name);
        field(form, 1, 0, "Type", choices.get("type"));
        field(form, 1, 2, "Verification", choices.get("verification"));
        field(form, 2, 0, "Status", choices.get("status"));
        field(form, 2, 2, "Reviewed by", reviewedBy);
        field(form, 3, 0, "Review date", reviewDate);
        place(form, new JLabel("YYYY-MM-DD"), 3, 2, 2, 0);
        place(form, new JLabel("Requirement (\"shall\" statement) *"), 4, 0, 1, 0);
        place(form, new JScrollPane(text), 4, 1, 3, 1);
        place(form, hint, 5, 1, 3, 1);
        place(form, new JLabel("Acceptance criterion"), 6, 0, 1, 0);
        place(form, new JScrollPane(criterion), 6, 1, 3, 1);
        place(form, new JLabel("Rationale"), 7, 0, 1, 0);
        place(form, new JScrollPane(rationale), 7, 1, 3, 1);
        place(form, links, 8, 0, 4, 1);
        return form;
    }

    private void updateHint() {
        hint.setText(OperationalScenarios.hasShall(text.getText()) ? " " : "Consider using “shall” in the statement.");
    }

    void select(int index) {
        loading = true;
        try {
            current = index;
            duplicate.setEnabled(index >= 0);
            delete.setEnabled(index >= 0);
            cards.show(details, index < 0 ? "empty" : "form");
            if (index < 0) return;
            table.setRowSelectionInterval(index, index);
            table.scrollRectToVisible(table.getCellRect(index, 0, true));
            var item = data.requirement(index);
            id.setText(item.path("id").asText());
            fields.forEach((key, field) -> {
                field.setText(item.path(key).asText());
                field.setCaretPosition(0);
            });
            choices.forEach((key, choice) -> choice.getModel().setSelectedItem(item.path(key).asText()));
            updateHint();
            links.showScenarios(index);
            scroll.getVerticalScrollBar().setValue(0);
        } finally {
            loading = false;
        }
    }

    void refreshLinks() {
        if (current < 0) return;
        links.showScenarios(current);
        model.fireTableRowsUpdated(0, data.requirementCount() - 1);
        table.revalidate();
    }

    private void edited() {
        model.fireTableRowsUpdated(current, current);
        resizeRow(current);
        changed.run();
    }

    private void append(boolean copy) {
        if (copy) data.duplicateRequirement(current);
        else data.addRequirement();
        int next = data.requirementCount() - 1;
        model.fireTableRowsInserted(next, next);
        select(next);
        changed.run();
        text.requestFocusInWindow();
        text.selectAll();
    }

    private void deleteCurrent() {
        var linked = data.scenarioIds(current).stream().map(data::scenarioLabel).toList();
        if (!confirmDelete(this, OperationalScenarios.label(data.requirement(current)), linked)) return;
        loading = true;
        try {
            data.removeRequirement(current);
            model.fireTableRowsDeleted(current, current);
        } finally {
            loading = false;
        }
        select(Math.min(current, data.requirementCount() - 1));
        changed.run();
    }

    private void resizeRow(int row) {
        int height = table.getRowHeight();
        for (int column = 1; column <= 2; column++) {
            var cell = table.prepareRenderer(table.getCellRenderer(row, column), row, column);
            cell.setSize(Math.max(1, table.getCellRect(row, column, false).width), Short.MAX_VALUE);
            height = Math.max(height, cell.getPreferredSize().height + table.getRowMargin());
        }
        if (table.getRowHeight(row) != height) table.setRowHeight(row, height);
    }

    private static final class WrappedText extends JTextArea implements TableCellRenderer {
        WrappedText() {
            setLineWrap(true);
            setWrapStyleWord(true);
            setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
        }

        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                                  boolean focus, int row, int column) {
            setText(value.toString());
            setFont(table.getFont());
            setForeground(selected ? table.getSelectionForeground() : table.getForeground());
            setBackground(selected ? table.getSelectionBackground() : table.getBackground());
            return this;
        }
    }

    private final class RequirementList extends AbstractTableModel {
        private final String[] headers = {"ID", "Requirement", "Scenarios", "Verification", "Status"};
        @Override public int getRowCount() { return data.requirementCount(); }
        @Override public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int column) { return headers[column]; }
        @Override public Object getValueAt(int row, int column) {
            var item = data.requirement(row);
            return switch (column) {
                case 0 -> item.path("id").asText();
                case 1 -> item.path("text").asText();
                case 2 -> String.join(", ", data.scenarioIds(row));
                case 3 -> item.path("verification").asText();
                case 4 -> item.path("status").asText();
                default -> throw new IndexOutOfBoundsException(column);
            };
        }
    }
}
