package odme.odmeeditor;

import odme.odmeeditor.DatasetAssignment.Scope;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

final class AssignDatasetDialog {
    private final ScenarioCatalog catalog;
    private final Set<String> selected;
    private final JComboBox<String> dataset;
    private final JTextField seed = new JTextField(20);
    private final JTextField prefix = new JTextField(20);
    private final JComboBox<String> element;
    private final JLabel summary = new JLabel();
    private final ButtonGroup scopes = new ButtonGroup();
    private final JPanel options = new JPanel(new GridLayout(0, 1, 0, 5));
    private Scope scope = Scope.SELECTED;

    AssignDatasetDialog(ScenarioCatalog catalog, Set<String> selected) {
        this.catalog = catalog;
        this.selected = selected;
        var names = new LinkedHashSet<>(List.of("Training", "Validation", "Test-ID", "Test-A", "Test-B", "Reference"));
        catalog.scenarios().stream().map(ScenarioCatalog.Scenario::dataset)
                .filter(name -> !name.isBlank()).forEach(names::add);
        names.add("");
        dataset = new JComboBox<>(names.toArray(String[]::new));
        dataset.setEditable(true);
        element = new JComboBox<>(DatasetAssignment.elements(catalog).toArray(String[]::new));
        element.setPrototypeDisplayValue("lightingSpec=Day_LightsOff");

        options.setBorder(BorderFactory.createTitledBorder("Apply to"));
        addOption(Scope.SELECTED, "Selected scenarios", null);
        addOption(Scope.SEED, "Scenarios with seed", seed);
        addOption(Scope.PREFIX, "Scenarios whose name starts with", prefix);
        addOption(Scope.ELEMENT, "Scenarios with ODD element", element);
        addOption(Scope.BEHAVIOR, "All scenarios with a behavior tree", null);

        DocumentListener listener = new DocumentListener() {
            public void insertUpdate(DocumentEvent event) { refresh(); }
            public void removeUpdate(DocumentEvent event) { refresh(); }
            public void changedUpdate(DocumentEvent event) { refresh(); }
        };
        ((JTextField) dataset.getEditor().getEditorComponent()).getDocument().addDocumentListener(listener);
        seed.getDocument().addDocumentListener(listener);
        prefix.getDocument().addDocumentListener(listener);
        element.addActionListener(event -> refresh());
        refresh();
    }

    private void addOption(Scope value, String label, JComponent input) {
        JRadioButton radio = new JRadioButton(label, scope == value);
        scopes.add(radio);
        radio.addActionListener(event -> {
            scope = value;
            refresh();
            if (input != null) {
                input.requestFocusInWindow();
            }
        });
        JPanel row = new JPanel(new GridLayout(1, 2, 8, 0));
        row.add(radio);
        if (input != null) {
            row.add(input);
        }
        options.add(row);
    }

    private DatasetAssignment plan() {
        String filter = switch (scope) {
            case SEED -> seed.getText().trim();
            case PREFIX -> prefix.getText();
            case ELEMENT -> Objects.toString(element.getSelectedItem(), "");
            default -> "";
        };
        String name = dataset.getEditor().getItem().toString().trim();
        return DatasetAssignment.plan(catalog, scope, filter, selected, name);
    }

    private void refresh() {
        seed.setEnabled(scope == Scope.SEED);
        prefix.setEnabled(scope == Scope.PREFIX);
        element.setEnabled(scope == Scope.ELEMENT);
        var preview = plan();
        summary.setText("Scenarios to change: " + preview.changes().size()
                + "     Already assigned to a different dataset: " + preview.overwrites());
    }

    boolean show(Component owner) {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        JPanel field = new JPanel(new BorderLayout(10, 4));
        field.add(new JLabel("Dataset:"), BorderLayout.WEST);
        field.add(dataset, BorderLayout.CENTER);
        field.add(new JLabel("Leave the dataset name empty to clear an assignment."), BorderLayout.SOUTH);
        panel.add(field, BorderLayout.NORTH);
        panel.add(options, BorderLayout.CENTER);
        panel.add(summary, BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(owner, panel, "Assign Dataset", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return false;
        }
        var assignment = plan();
        if (assignment.changes().isEmpty()) {
            return false;
        }
        if (assignment.overwrites() > 0) {
            String action = assignment.dataset().isEmpty() ? "Clear" : "Replace";
            if (JOptionPane.showConfirmDialog(owner, action + " existing dataset assignments for "
                    + assignment.overwrites() + " scenario(s)?", "Assign Dataset",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
                return false;
            }
        }
        assignment.apply();
        return true;
    }
}
