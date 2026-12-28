package odme.odmeeditor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import odme.sampling.PairwiseCoverage.Pair;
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

    /** Separate the Swing controls from the modal window so selection and validation work headlessly. */
    static final class Form {
        final JComboBox<String> first = new JComboBox<>();
        final JComboBox<String> second = new JComboBox<>();
        final JTextArea reason = new JTextArea(4, 36);
        final JLabel warning = new JLabel(" ");
        final JButton ok;
        private final PairwiseView view;
        private final PairExclusions.Key fixed;

        Form(PairwiseView view, Pair selected, PairExclusions.Key fixed, String previous) {
            this.view = view;
            this.fixed = fixed;
            ok = new JButton(fixed == null ? "Exclude pair" : "Save");
            reason.setLineWrap(true);
            reason.setWrapStyleWord(true);
            reason.setText(previous);
            if (fixed == null) {
                configure(first);
                configure(second);
                for (var parameter : view.all().parameters()) first.addItem(parameter.path());
                if (selected != null) first.setSelectedItem(selected.first().path());
                first.addActionListener(event -> populateSecond((String) second.getSelectedItem()));
                populateSecond(selected == null ? null : selected.second().path());
                second.addActionListener(event -> refresh());
            }
            reason.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent event) { refresh(); }
                public void removeUpdate(DocumentEvent event) { refresh(); }
                public void changedUpdate(DocumentEvent event) { refresh(); }
            });
            refresh();
        }

        private void configure(JComboBox<String> combo) {
            combo.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list, Object value,
                        int index, boolean selected, boolean focus) {
                    var path = (String) value;
                    super.getListCellRendererComponent(list, view.label(path), index, selected, focus);
                    if (index >= 0 && selected) list.setToolTipText(path);
                    return this;
                }
            });
        }

        private void populateSecond(String prefer) {
            second.removeAllItems();
            for (var parameter : view.all().parameters()) {
                if (!parameter.path().equals(first.getSelectedItem())) second.addItem(parameter.path());
            }
            if (prefer != null) second.setSelectedItem(prefer);
            refresh();
        }

        PairExclusions.Key key() {
            if (fixed != null) return fixed;
            if (first.getSelectedItem() == null || second.getSelectedItem() == null) return null;
            return new PairExclusions.Key((String) first.getSelectedItem(), (String) second.getSelectedItem());
        }

        private void refresh() {
            first.setToolTipText((String) first.getSelectedItem());
            second.setToolTipText((String) second.getSelectedItem());
            var key = key();
            boolean duplicate = fixed == null && view.exclusions().stream().anyMatch(e -> e.key().equals(key));
            warning.setText(duplicate ? "This pair is already excluded." : " ");
            ok.setEnabled(key != null && !duplicate && PairExclusions.validReason(reason.getText()));
        }

        boolean show(Component parent) {
            var label = new JLabel("Reason (required)");
            label.setLabelFor(reason);
            var cancel = new JButton("Cancel");
            Object[] fields = fixed == null
                    ? new Object[]{"This pair will no longer count in the pairwise coverage.",
                            "Parameter 1", first, "Parameter 2", second, warning, label, new JScrollPane(reason)}
                    : new Object[]{fixed.first(), fixed.second(), label, new JScrollPane(reason)};
            var pane = new JOptionPane(fields, JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION,
                    null, new Object[]{ok, cancel}, ok);
            ok.addActionListener(event -> pane.setValue(JOptionPane.OK_OPTION));
            cancel.addActionListener(event -> pane.setValue(JOptionPane.CANCEL_OPTION));
            var dialog = pane.createDialog(parent, fixed == null ? "Exclude pair" : "Edit reason");
            dialog.setVisible(true);
            dialog.dispose();
            return Integer.valueOf(JOptionPane.OK_OPTION).equals(pane.getValue());
        }
    }
}
