package odme.odmeeditor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;

final class ExcludedPairsPanel extends JPanel {
    ExcludedPairsPanel(List<PairwiseView.Exclusion> entries, Consumer<PairwiseView.Exclusion> edit,
                       Consumer<PairwiseView.Exclusion> remove) {
        super(new BorderLayout(6, 0));
        setBorder(BorderFactory.createTitledBorder("Excluded pairs"));
        var table = new JTable(new AbstractTableModel() {
            private final String[] headers = {"Parameter 1", "Parameter 2", "Reason"};
            @Override public int getRowCount() { return entries.size(); }
            @Override public int getColumnCount() { return headers.length; }
            @Override public String getColumnName(int column) { return headers[column]; }
            @Override public Object getValueAt(int row, int column) {
                var item = entries.get(row);
                return switch (column) {
                    case 0 -> item.firstLabel();
                    case 1 -> item.secondLabel();
                    case 2 -> item.active() ? item.reason() : item.status() + " — " + item.reason();
                    default -> throw new IndexOutOfBoundsException();
                };
            }
        }) {
            @Override public String getToolTipText(MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int col = columnAtPoint(event.getPoint());
                if (row < 0 || col < 0) return null;
                var key = entries.get(convertRowIndexToModel(row)).key();
                return switch (convertColumnIndexToModel(col)) {
                    case 0 -> key.first();
                    case 1 -> key.second();
                    default -> getValueAt(row, col).toString();
                };
            }
        };
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setPreferredScrollableViewportSize(new Dimension(690, 3 * table.getRowHeight()));
        table.getColumnModel().getColumn(2).setPreferredWidth(170);
        add(new JScrollPane(table), BorderLayout.CENTER);
        if (edit != null && remove != null) {
            var buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 4));
            var editButton = new JButton("Edit reason…");
            var removeButton = new JButton("Remove");
            buttons.add(editButton);
            buttons.add(removeButton);
            add(buttons, BorderLayout.EAST);
            table.getSelectionModel().addListSelectionListener(event -> {
                boolean selected = table.getSelectedRow() >= 0;
                editButton.setEnabled(selected);
                removeButton.setEnabled(selected);
            });
            editButton.addActionListener(event -> edit.accept(entries.get(table.getSelectedRow())));
            removeButton.addActionListener(event -> remove.accept(entries.get(table.getSelectedRow())));
            table.setRowSelectionInterval(0, 0);
        }
    }

    static String askReason(Component parent, PairExclusions.Key key, String previous) {
        var reason = new JTextArea(previous, 4, 36);
        reason.setLineWrap(true);
        reason.setWrapStyleWord(true);
        var label = new JLabel("Reason");
        label.setLabelFor(reason);
        var ok = new JButton("OK");
        var cancel = new JButton("Cancel");
        var pane = new JOptionPane(new Object[]{key.first(), key.second(), label, new JScrollPane(reason)},
                JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION, null, new Object[]{ok, cancel}, ok);
        ok.setEnabled(PairExclusions.validReason(previous));
        reason.getDocument().addDocumentListener(new DocumentListener() {
            private void refresh() { ok.setEnabled(PairExclusions.validReason(reason.getText())); }
            public void insertUpdate(DocumentEvent event) { refresh(); }
            public void removeUpdate(DocumentEvent event) { refresh(); }
            public void changedUpdate(DocumentEvent event) { refresh(); }
        });
        ok.addActionListener(event -> pane.setValue(JOptionPane.OK_OPTION));
        cancel.addActionListener(event -> pane.setValue(JOptionPane.CANCEL_OPTION));
        var dialog = pane.createDialog(parent, previous == null ? "Exclude pair" : "Edit reason");
        dialog.setVisible(true);
        dialog.dispose();
        return Integer.valueOf(JOptionPane.OK_OPTION).equals(pane.getValue()) ? reason.getText() : null;
    }
}
