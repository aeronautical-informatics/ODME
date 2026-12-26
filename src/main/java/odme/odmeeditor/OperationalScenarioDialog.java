package odme.odmeeditor;

import com.fasterxml.jackson.databind.node.ObjectNode;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Project-level descriptions. Opening this dialog never saves or switches the active model. */
public final class OperationalScenarioDialog extends JDialog {
    private static final String TITLE = "Operational Scenario Editor";
    private record Input(Path folder, OperationalScenarios data, OperationalParameters parameters, DynamicScenarios trees) {}

    public static void open(JFrame owner, Path project, String name) {
        BackgroundTaskRunner.run(owner, TITLE, "Reading operational scenarios…",
                () -> new Input(project, OperationalScenarios.load(project), OperationalParameters.load(project, name),
                        DynamicScenarios.scan(project)),
                input -> new OperationalScenarioDialog(owner, name, input).setVisible(true));
    }

    private final OperationalScenarios data;
    private final String title;
    private final String project;
    private final Path folder;
    private final BehaviorTreeSelector treeSelector;
    private final JTabbedPane tabs = new JTabbedPane();
    private final OperationalRequirementsPanel requirements;
    private final TracePanels traces;
    private final OperationalLinks links;
    private final ScenarioListModel listModel = new ScenarioListModel();
    private final JTable list;
    private final JButton duplicate = new JButton("Duplicate");
    private final JButton delete = new JButton("Delete");
    private final CardLayout cards = new CardLayout();
    private final JPanel details = new JPanel(cards);
    private final JTextField id = new JTextField();
    private final JTextField name = new JTextField();
    private final JComboBox<String> category = new JComboBox<>(new String[]{"", "Nominal", "Off-nominal"});
    private final JComboBox<String> risk = new JComboBox<>(new String[]{"", "Low", "Medium", "High"});
    private final JComboBox<String> status = new JComboBox<>(new String[]{"", "Draft", "Reviewed", "Approved"});
    private final JTextField reviewedBy = new JTextField();
    private final JTextField reviewDate = new JTextField();
    private final JTextArea description = multiline();
    private final JTextArea purpose = multiline();
    private final JCheckBox intended = new JCheckBox("Start outside the ODD is intended");
    private final JTextField reason = new JTextField();
    private final OperationalScenarioRows conditions;
    private final OperationalScenarioRows events;
    private final JScrollPane scroll;
    private final Map<String, JTextComponent> fields;
    private int current = -1;
    private boolean loading;
    private boolean dirty;

    private OperationalScenarioDialog(JFrame owner, String project, Input input) {
        super(owner, TITLE + " — " + project, true);
        title = getTitle();
        this.project = project;
        data = input.data();
        folder = input.folder();
        treeSelector = new BehaviorTreeSelector(data, input.trees(), this::markChanged);
        links = new OperationalLinks(data, this::markChanged);
        requirements = new OperationalRequirementsPanel(data, this::markChanged);
        list = new JTable(listModel);
        id.setEditable(false);
        category.setEditable(true);
        reviewDate.setToolTipText("YYYY-MM-DD");
        fields = Map.of("name", name, "category", (JTextComponent) category.getEditor().getEditorComponent(),
                "reviewedBy", reviewedBy, "reviewDate", reviewDate, "description", description, "purpose", purpose);
        conditions = new OperationalScenarioRows(false, input.parameters(), this::markChanged);
        events = new OperationalScenarioRows(true, input.parameters(), this::markChanged);
        scroll = new JScrollPane(form(), JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        details.add(scroll, "form");
        details.add(new JLabel("Choose New to describe an operational scenario.", SwingConstants.CENTER), "empty");
        details.setMinimumSize(new Dimension(560, 250));
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, navigation(), details);
        split.setDividerLocation(340);
        split.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        tabs.addTab("Scenarios", split);
        tabs.addTab("Requirements", requirements);
        traces = new TracePanels(folder, project, data);
        tabs.addTab("Traceability matrix", traces.matrix);
        tabs.addTab("Trace checks", traces.checks);
        tabs.addChangeListener(e -> {
            commit();
            var tab = tabs.getSelectedComponent();
            traces.select(tab);
            if (tab == requirements) requirements.refreshLinks();
            else if (tab == split && current >= 0) links.showRequirements(id.getText());
        });
        add(tabs, BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        var export = new JButton("Export XML…");
        export.addActionListener(e -> exportXml());
        var save = new JButton("Save");
        var close = new JButton("Close");
        save.addActionListener(e -> save());
        close.addActionListener(e -> closeEditor());
        actions.add(new JLabel("* Required"));
        actions.add(export);
        actions.add(save);
        actions.add(close);
        add(actions, BorderLayout.SOUTH);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { closeEditor(); }
        });
        bindFields();
        select(data.size() == 0 ? -1 : 0);
        var bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1160, bounds.width - 30), Math.min(730, bounds.height - 30));
        setLocationRelativeTo(owner);
    }

    private JPanel navigation() {
        var panel = new JPanel(new BorderLayout());
        panel.setMinimumSize(new Dimension(285, 250));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getTableHeader().setReorderingAllowed(false);
        list.setRowHeight(Math.max(26, list.getRowHeight()));
        list.getColumnModel().getColumn(0).setPreferredWidth(58);
        list.getColumnModel().getColumn(1).setPreferredWidth(165);
        list.getColumnModel().getColumn(2).setPreferredWidth(100);
        list.getSelectionModel().addListSelectionListener(event -> {
            if (event.getValueIsAdjusting() || loading) return;
            int index = list.getSelectedRow();
            if (index < 0 && current >= 0) list.setRowSelectionInterval(current, current);
            else if (index != current) select(index);
        });
        panel.add(new JScrollPane(list), BorderLayout.CENTER);
        var controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 6));
        var create = new JButton("New");
        create.addActionListener(e -> append(false));
        duplicate.addActionListener(e -> append(true));
        delete.addActionListener(e -> deleteCurrent());
        controls.add(create);
        controls.add(duplicate);
        controls.add(delete);
        var update = new JButton("Update scenario files…");
        update.addActionListener(e -> updateScenarios());
        var actions = new JPanel(new BorderLayout());
        actions.add(controls, BorderLayout.NORTH);
        actions.add(update, BorderLayout.SOUTH);
        panel.add(actions, BorderLayout.SOUTH);
        return panel;
    }

    static JTextArea multiline() {
        var text = new JTextArea(3, 32);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        return text;
    }

    static JPanel editorForm() {
        var form = new JPanel(new GridBagLayout()) {
            // Let the viewport determine the width even with long names and reasons.
            @Override public Dimension getPreferredSize() {
                var size = super.getPreferredSize();
                if (getParent() instanceof JViewport viewport) size.width = viewport.getExtentSize().width;
                return size;
            }
        };
        form.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        return form;
    }

    private JPanel form() {
        var form = editorForm();
        var general = new JPanel(new GridBagLayout());
        general.setBorder(BorderFactory.createTitledBorder("General"));
        field(general, 0, 0, "ID", id);
        field(general, 0, 2, "Name *", name);
        field(general, 1, 0, "Category", category);
        field(general, 1, 2, "Risk", risk);
        field(general, 2, 0, "Status", status);
        field(general, 2, 2, "Reviewed by", reviewedBy);
        field(general, 3, 0, "Review date", reviewDate);
        place(general, new JLabel("YYYY-MM-DD"), 3, 2, 2, 0);
        place(general, new JLabel("Description *"), 4, 0, 1, 0);
        place(general, new JScrollPane(description), 4, 1, 3, 1);
        place(general, new JLabel("What it exercises"), 5, 0, 1, 0);
        place(general, new JScrollPane(purpose), 5, 1, 3, 1);
        place(form, general, 0, 0, 1, 1);
        place(form, conditions, 1, 0, 1, 1);
        place(form, events, 2, 0, 1, 1);
        place(form, links, 3, 0, 1, 1);
        var outside = new JPanel(new BorderLayout(6, 4));
        outside.add(intended, BorderLayout.NORTH);
        outside.add(new JLabel("Reason"), BorderLayout.WEST);
        outside.add(reason, BorderLayout.CENTER);
        place(form, treeSelector, 4, 0, 1, 1);
        place(form, outside, 5, 0, 1, 1);
        return form;
    }

    static void field(JPanel panel, int row, int col, String text, JComponent input) {
        var label = new JLabel(text);
        label.setLabelFor(input);
        place(panel, label, row, col, 1, 0);
        place(panel, input, row, col + 1, 1, 1);
    }

    static void place(JPanel panel, Component child, int row, int col, int width, double weight) {
        var c = new GridBagConstraints();
        c.gridx = col;
        c.gridy = row;
        c.gridwidth = width;
        c.weightx = weight;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(3, 5, 3, 5);
        panel.add(child, c);
    }

    private void bindFields() {
        fields.forEach((key, field) -> listen(field, () -> {
            data.get(current).put(key, field.getText());
            if (key.equals("name") || key.equals("category")) listModel.fireTableRowsUpdated(current, current);
        }));
        bindChoice(risk, "risk");
        bindChoice(status, "status");
        intended.addActionListener(e -> {
            reason.setEnabled(intended.isSelected());
            outside().put("intended", intended.isSelected());
            markChanged();
        });
        listen(reason, () -> outside().put("reason", reason.getText()));
    }

    private ObjectNode outside() {
        var item = data.get(current);
        if (item.get("startOutsideOdd") instanceof ObjectNode object) return object;
        return item.putObject("startOutsideOdd");
    }

    private void listen(JTextComponent field, Runnable update) {
        onTextChange(field, () -> {
            if (loading || current < 0) return;
            update.run();
            markChanged();
        });
    }

    static void onTextChange(JTextComponent field, Runnable update) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { update.run(); }
            public void removeUpdate(DocumentEvent e) { update.run(); }
            public void changedUpdate(DocumentEvent e) { update.run(); }
        });
    }

    private void bindChoice(JComboBox<String> choice, String key) {
        choice.addActionListener(e -> {
            if (loading || current < 0) return;
            data.get(current).put(key, (String) choice.getSelectedItem());
            markChanged();
        });
    }

    private void markChanged() {
        if (loading || dirty) return;
        dirty = true;
        setTitle(title + " *");
    }

    private void commit() {
        conditions.commit();
        events.commit();
    }

    private void select(int index) {
        commit();
        loading = true;
        try {
            current = index;
            duplicate.setEnabled(index >= 0);
            delete.setEnabled(index >= 0);
            var item = index < 0 ? null : data.get(index);
            conditions.bind(item);
            events.bind(item);
            cards.show(details, item == null ? "empty" : "form");
            if (item == null) return;
            list.setRowSelectionInterval(index, index);
            list.scrollRectToVisible(list.getCellRect(index, 0, true));
            id.setText(item.path("id").asText());
            links.showRequirements(id.getText());
            treeSelector.bind(index);
            category.getModel().setSelectedItem(item.path("category").asText());
            fields.forEach((key, field) -> {
                field.setText(item.path(key).asText());
                field.setCaretPosition(0);
            });
            risk.getModel().setSelectedItem(item.path("risk").asText());
            status.getModel().setSelectedItem(item.path("status").asText());
            var outside = item.path("startOutsideOdd");
            intended.setSelected(outside.path("intended").asBoolean());
            reason.setText(outside.path("reason").asText());
            reason.setEnabled(intended.isSelected());
            scroll.getVerticalScrollBar().setValue(0);
        } finally {
            loading = false;
        }
    }

    private void append(boolean copy) {
        commit();
        if (copy) data.duplicate(current);
        else data.add();
        int next = data.size() - 1;
        listModel.fireTableRowsInserted(next, next);
        select(next);
        markChanged();
        name.requestFocusInWindow();
        name.selectAll();
    }

    static boolean confirmDelete(Component parent, String label, List<String> linked) {
        String question = "Delete " + label + " from this project?";
        Object message = question;
        if (!linked.isEmpty()) {
            var names = new JTextArea(String.join("\n", linked), Math.min(8, linked.size()), 36);
            names.setEditable(false);
            names.setCaretPosition(0);
            message = new Object[]{question, "This will also remove links to", new JScrollPane(names)};
        }
        return JOptionPane.showConfirmDialog(parent, message, TITLE,
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private void deleteCurrent() {
        commit();
        if (!confirmDelete(this, OperationalScenarios.label(data.get(current)), data.linkedRequirements(id.getText()))) {
            return;
        }
        int removed = current;
        loading = true;
        try {
            data.remove(removed);
            listModel.fireTableRowsDeleted(removed, removed);
        } finally {
            loading = false;
        }
        select(Math.min(removed, data.size() - 1));
        markChanged();
    }

    private boolean save() {
        commit();
        try {
            try {
                data.save(false);
            } catch (OperationalScenarios.Conflict conflict) {
                if (JOptionPane.showConfirmDialog(this, conflict.getMessage(), TITLE,
                        JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return false;
                data.save(true);
            }
            dirty = false;
            setTitle(title);
            return true;
        } catch (OperationalScenarios.InvalidScenario invalid) {
            tabs.setSelectedIndex(0);
            select(invalid.index());
            JOptionPane.showMessageDialog(this, invalid.getMessage(), TITLE, JOptionPane.WARNING_MESSAGE);
        } catch (OperationalScenarios.InvalidRequirement invalid) {
            tabs.setSelectedComponent(requirements);
            requirements.select(invalid.index());
            JOptionPane.showMessageDialog(this, invalid.getMessage(), TITLE, JOptionPane.WARNING_MESSAGE);
        } catch (IOException | SecurityException ex) {
            JOptionPane.showMessageDialog(this, "Could not save " + OperationalScenarios.FILE + ". " + ex.getMessage(),
                    TITLE, JOptionPane.ERROR_MESSAGE);
        }
        return false;
    }

    private void updateScenarios() {
        commit();
        if (dirty && (JOptionPane.showConfirmDialog(this, "Save changes before updating scenario files?", TITLE,
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION || !save())) return;

        BackgroundTaskRunner.run(this, TITLE, "Checking dynamic scenario files…",
                () -> DynamicScenarios.scan(folder).plan(data), plan -> {
                    String summary = plan.total() + " dynamic scenarios, " + plan.linked() + " linked. "
                            + plan.changes().size() + " files will be updated.\n"
                            + plan.unmerged() + " never merged and skipped.";
                    if (plan.changes().isEmpty()) {
                        showUpdateResult(summary, plan.failures());
                        return;
                    }
                    if (JOptionPane.showConfirmDialog(this, summary + "\nUpdate these files?", TITLE,
                            JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
                    BackgroundTaskRunner.run(this, TITLE, "Updating dynamic scenario files…", plan::apply, errors -> {
                        int written = plan.changes().size() - (errors.size() - plan.failures().size());
                        showUpdateResult(written + " files updated. " + plan.unmerged() + " never merged and skipped.", errors);
                    });
                });
    }

    private void showUpdateResult(String summary, List<String> errors) {
        if (errors.isEmpty()) {
            JOptionPane.showMessageDialog(this, summary, TITLE, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        var files = new JTextArea(String.join("\n", errors), Math.min(10, errors.size()), 55);
        files.setEditable(false);
        files.setCaretPosition(0);
        JOptionPane.showMessageDialog(this, new Object[]{summary, "Could not read or update", new JScrollPane(files)},
                TITLE, JOptionPane.WARNING_MESSAGE);
    }

    private void exportXml() {
        commit();
        if (dirty && (JOptionPane.showConfirmDialog(this, "Save changes before exporting XML?", TITLE,
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION || !save())) return;

        var omitted = new ArrayList<String>();
        var dialog = FileExport.dialog(this);
        var export = new FileExport(dialog.select(), dialog.replace(), path -> {
            if (omitted.isEmpty()) dialog.success().accept(path);
            else JOptionPane.showMessageDialog(this, "Saved " + path + "\nSkipped links to missing scenarios\n"
                    + String.join("\n", omitted), TITLE, JOptionPane.WARNING_MESSAGE);
        }, dialog.error());
        export.save("operational_scenarios.xml", out -> omitted.addAll(OperationalScenarioXml.write(data, project, out)));
    }

    private void closeEditor() {
        commit();
        if (dirty) {
            String[] options = {"Save", "Don't save", "Cancel"};
            int choice = JOptionPane.showOptionDialog(this, "Save changes to operational scenarios and requirements?", TITLE,
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
            if (choice != 1 && (choice != 0 || !save())) return;
        }
        traces.select(null);
        dispose();
    }

    private final class ScenarioListModel extends AbstractTableModel {
        private final String[] headers = {"ID", "Name", "Category"};
        private final String[] keys = {"id", "name", "category"};
        @Override public int getRowCount() { return data.size(); }
        @Override public int getColumnCount() { return headers.length; }
        @Override public String getColumnName(int column) { return headers[column]; }
        @Override public Object getValueAt(int row, int column) { return data.get(row).path(keys[column]).asText(); }
    }
}
