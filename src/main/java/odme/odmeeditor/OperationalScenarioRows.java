package odme.odmeeditor;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;

/** Ordered conditions or events. Moving a row moves the original object, including its extra fields. */
final class OperationalScenarioRows extends JPanel {
    private final String key;
    private final List<String> fields;
    private final String[] headers;
    private final int offset;
    private final Runnable changed;
    private ArrayNode rows;
    private final JTable table;
    private final JScrollPane scroll;
    private final Rows model = new Rows();
    private final JButton remove = new JButton("Remove");
    private final JButton up = new JButton("Up");
    private final JButton down = new JButton("Down");

    OperationalScenarioRows(boolean events, OperationalParameters parameters, Runnable changed) {
        super(new BorderLayout());
        this.changed = changed;
        key = events ? "events" : "startConditions";
        fields = events ? OperationalScenarios.EVENTS : OperationalScenarios.CONDITIONS;
        offset = events ? 1 : 0;
        headers = events ? new String[]{"#", "Trigger", "Event", "Expected output"}
                : new String[]{"Condition", "Value", "Model parameter", "Basis"};
        setBorder(BorderFactory.createTitledBorder(events ? "Events and expected output" : "Start conditions"));
        table = new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setRowHeight(Math.max(24, table.getRowHeight()));
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        var text = new JTextField();
        table.setDefaultEditor(String.class, new DefaultCellEditor(text));
        text.getDocument().addDocumentListener(new DocumentListener() {
            private void edited() { if (table.isEditing()) changed.run(); }
            public void insertUpdate(DocumentEvent e) { edited(); }
            public void removeUpdate(DocumentEvent e) { edited(); }
            public void changedUpdate(DocumentEvent e) { edited(); }
        });
        if (events) {
            table.getColumnModel().getColumn(0).setMaxWidth(45);
        } else {
            configureParameters(parameters);
            table.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(
                    new JComboBox<>(new String[]{"", "Given", "Agreed", "Provisional"})));
        }
        scroll = new JScrollPane(table);
        add(scroll, BorderLayout.CENTER);
        var controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        var add = new JButton("Add");
        controls.add(add);
        controls.add(remove);
        controls.add(up);
        controls.add(down);
        add(controls, BorderLayout.SOUTH);
        add.addActionListener(e -> {
            commit();
            rows.addObject();
            refresh(rows.size() - 1);
            table.editCellAt(rows.size() - 1, offset);
            if (table.getEditorComponent() != null) table.getEditorComponent().requestFocusInWindow();
        });
        remove.addActionListener(e -> {
            commit();
            int index = table.getSelectedRow();
            if (index < 0) return;
            rows.remove(index);
            refresh(Math.min(index, rows.size() - 1));
        });
        up.addActionListener(e -> move(-1));
        down.addActionListener(e -> move(1));
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        updateButtons();
    }

    private void configureParameters(OperationalParameters parameters) {
        var column = table.getColumnModel().getColumn(2);
        column.setPreferredWidth(180);
        var choices = new JComboBox<String>();
        choices.addItem("");
        parameters.paths().forEach(choices::addItem);
        choices.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                     boolean selected, boolean focus) {
                String path = value == null ? "" : value.toString();
                super.getListCellRendererComponent(list, parameters.label(path), index, selected, focus);
                setToolTipText(path.isEmpty() ? null : parameters.labels().containsKey(path) ? path : parameters.label(path));
                return this;
            }
        });
        column.setCellEditor(new DefaultCellEditor(choices) {
            @Override public Component getTableCellEditorComponent(JTable source, Object value, boolean selected,
                                                                    int row, int col) {
                // A stale path must survive entering and leaving the cell without choosing a replacement.
                if (choices.getItemCount() > parameters.paths().size() + 1) {
                    choices.removeItemAt(choices.getItemCount() - 1);
                }
                String path = value.toString();
                if (!path.isEmpty() && !parameters.labels().containsKey(path)) choices.addItem(path);
                return super.getTableCellEditorComponent(source, value, selected, row, col);
            }
        });
        column.setCellRenderer(new DefaultTableCellRenderer() {
            @Override protected void setValue(Object value) {
                String path = value.toString();
                setText(parameters.label(path));
                setToolTipText(path.isEmpty() ? null : parameters.labels().containsKey(path) ? path : parameters.label(path));
            }
        });
    }

    void bind(ObjectNode scenario) {
        rows = scenario == null ? null : scenario.withArray(key);
        model.fireTableDataChanged();
        resizeTable();
        scroll.getViewport().setViewPosition(new java.awt.Point());
        updateButtons();
    }

    private void resizeTable() {
        int visible = Math.max(1, Math.min(model.getRowCount(), 10));
        table.setPreferredScrollableViewportSize(new Dimension(560, visible * table.getRowHeight()));
        scroll.revalidate();
        revalidate();
    }

    void commit() {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
    }

    private void updateButtons() {
        int row = table.getSelectedRow();
        remove.setEnabled(row >= 0);
        up.setEnabled(row > 0);
        down.setEnabled(row >= 0 && row + 1 < model.getRowCount());
    }

    private void move(int delta) {
        commit();
        int from = table.getSelectedRow();
        int to = from + delta;
        if (from < 0 || to < 0 || to >= rows.size()) return;
        OperationalScenarios.move(rows, from, to);
        refresh(to);
    }

    private void refresh(int row) {
        model.fireTableDataChanged();
        resizeTable();
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
        }
        updateButtons();
        changed.run();
    }

    private final class Rows extends AbstractTableModel {
        @Override public int getRowCount() { return rows == null ? 0 : rows.size(); }
        @Override public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int column) { return headers[column]; }
        @Override public Class<?> getColumnClass(int column) { return column < offset ? Integer.class : String.class; }
        @Override public boolean isCellEditable(int row, int column) { return column >= offset; }
        @Override public Object getValueAt(int row, int column) {
            if (column < offset) return row + 1;
            return rows.get(row).path(fields.get(column - offset)).asText();
        }
        @Override public void setValueAt(Object value, int row, int column) {
            String text = value == null ? "" : value.toString();
            if (text.equals(getValueAt(row, column))) return;
            ((ObjectNode) rows.get(row)).put(fields.get(column - offset), text);
            fireTableCellUpdated(row, column);
            changed.run();
        }
    }
}
