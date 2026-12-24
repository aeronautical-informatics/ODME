package odme.odmeeditor;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;

final class DatasetReportDialog extends JDialog {
    private static final Color PASS = new Color(0x086548);
    private static final Color FAIL = new Color(0xAC2828);
    private static final Color NEUTRAL = new Color(0x535F70);
    private final DatasetReport report;
    private final JLabel status = heading("");
    private final JTable summary = table("Dataset", "Scenarios", "Static", "Dynamic", "Seeds",
            "ODD combinations", "Shared with Training", "Separated from Training by");
    private final JTable checks = table("Check", "Result");
    private final JTable failures = table("Scenario", "Reason");
    private final JLabel details = heading("");
    private final JList<String> heldOut = new JList<>();
    private final JComboBox<String> available = new JComboBox<>();
    private final JButton add = new JButton("Add");
    private final JButton remove = new JButton("Remove");

    static void open(JFrame owner, Path project) {
        BackgroundTaskRunner.run(owner, "Dataset Report", "Reading scenarios and checking datasets...",
                () -> DatasetReport.load(project, ScenarioCatalog.load(project)),
                report -> new DatasetReportDialog(owner, report).setVisible(true));
    }

    DatasetReportDialog(JFrame owner, DatasetReport report) {
        super(owner, "Dataset Report", true);
        this.report = report;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel body = new JPanel(new GridBagLayout());
        body.setBorder(BorderFactory.createEmptyBorder(4, 18, 18, 18));
        setContentPane(body);

        JPanel header = new JPanel(new BorderLayout(18, 0));
        JLabel project = heading(report.project().getFileName().toString());
        project.setFont(project.getFont().deriveFont(19f));
        header.add(project, BorderLayout.WEST);
        header.add(status, BorderLayout.CENTER);
        JButton export = new JButton("Export XML\u2026");
        export.addActionListener(event -> export());
        header.add(export, BorderLayout.EAST);

        widths(summary, 120, 80, 60, 75, 120, 138, 150, 265);
        widths(checks, 420, 120);
        widths(failures, 230, 800);
        checks.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        checks.getColumn("Result").setCellRenderer(new ResultRenderer());
        checks.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                showFailures();
            }
        });

        place(body, header, 0, 0, 2, 0, 0);
        place(body, section(heading("Dataset summary"), new JScrollPane(summary)), 0, 1, 2, 0, 0.4);
        place(body, section(heading("Independence checks"), new JScrollPane(checks)), 0, 2, 1, 0.58, 0.35);
        place(body, heldOutPanel(), 1, 2, 1, 0.42, 0.35);
        place(body, section(details, new JScrollPane(failures)), 0, 3, 2, 0, 0.25);
        refresh();
        setResizable(true);
        Dimension screen = getToolkit().getScreenSize();
        setSize(Math.min(1160, screen.width - 40), Math.min(780, screen.height - 70));
        setLocationRelativeTo(owner);
    }

    private JPanel heldOutPanel() {
        heldOut.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        heldOut.addListSelectionListener(event -> remove.setEnabled(!heldOut.isSelectionEmpty()));
        available.setPrototypeDisplayValue("runwaySpec=LIRF_RWY16L");
        add.addActionListener(event -> updateHeldOut(true));
        remove.addActionListener(event -> updateHeldOut(false));
        JPanel edit = new JPanel(new BorderLayout(6, 0));
        edit.add(available, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        buttons.add(add);
        buttons.add(remove);
        edit.add(buttons, BorderLayout.EAST);
        JPanel panel = section(heading("Held-out ODD elements"), new JScrollPane(heldOut));
        panel.add(edit, BorderLayout.SOUTH);
        return panel;
    }

    private void updateHeldOut(boolean adding) {
        var next = new ArrayList<>(report.heldOut());
        if (adding) {
            next.add((String) available.getSelectedItem());
        } else {
            next.remove(heldOut.getSelectedValue());
        }
        try {
            report.setHeldOut(next);
            refresh();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Cannot save held-out elements", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void refresh() {
        long failed = report.checks().stream().filter(DatasetReport.Check::failed).count();
        status.setText(failed == 0 ? "Pass" : "Fail  \u00b7  " + failed + (failed == 1 ? " check failed" : " checks failed"));
        status.setForeground(failed == 0 ? PASS : FAIL);
        heldOut.setListData(report.heldOut().toArray(String[]::new));
        remove.setEnabled(false);
        available.removeAllItems();
        report.elements().stream().filter(e -> !report.heldOut().contains(e)).forEach(available::addItem);
        add.setEnabled(available.getItemCount() > 0);
        var rows = clear(summary);
        for (var row : report.rows()) {
            rows.addRow(new Object[]{row.name(), row.scenarios().size(), row.staticCount(), row.dynamicCount(),
                    String.join(", ", row.seeds()), row.combinations().size(), row.shared().size(),
                    row.separatedBy().isEmpty() ? "\u2013" : row.separatedBy()});
        }
        int selection = checks.getSelectedRow();
        var results = clear(checks);
        for (var check : report.checks()) {
            results.addRow(new Object[]{check.name(), check.result()});
            if (selection < 0 && check.failed()) {
                selection = results.getRowCount() - 1;
            }
        }
        if (selection >= 0) {
            checks.setRowSelectionInterval(selection, selection);
        }
        showFailures();
    }

    private void showFailures() {
        var model = clear(failures);
        int index = checks.getSelectedRow();
        if (index < 0) {
            details.setText("Select a check to see affected scenarios");
            return;
        }
        var check = report.checks().get(index);
        details.setText(check.name() + "  \u00b7  " + check.failures().size() + " affected");
        for (var failure : check.failures()) {
            model.addRow(new Object[]{failure.name(), failure.reason()});
        }
    }

    private void export() {
        JFileChooser chooser = new JFileChooser(report.project().toFile());
        chooser.setFileFilter(new FileNameExtensionFilter("XML files", "xml"));
        chooser.setSelectedFile(report.project().resolve("dataset-report.xml").toFile());
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path path = chooser.getSelectedFile().toPath();
        if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")) {
            path = path.resolveSibling(path.getFileName() + ".xml");
        }
        if (Files.exists(path) && JOptionPane.showConfirmDialog(this, "Replace " + path + "?",
                "Export XML", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        Path target = path;
        BackgroundTaskRunner.run(this, "Export XML", "Writing dataset report...", () -> {
            DatasetReportXml.write(report, target);
            return target;
        }, saved -> JOptionPane.showMessageDialog(this, "Saved " + saved, "Export XML", JOptionPane.INFORMATION_MESSAGE));
    }

    private static DefaultTableModel clear(JTable table) {
        var model = (DefaultTableModel) table.getModel();
        model.setRowCount(0);
        return model;
    }

    private static JTable table(String... headers) {
        JTable table = new JTable(new DefaultTableModel(headers, 0)) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }

            @Override
            public String getToolTipText(MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int col = columnAtPoint(event.getPoint());
                return row < 0 || col < 0 ? null : String.valueOf(getValueAt(row, col));
            }
        };
        table.setRowHeight(Math.max(table.getRowHeight(), 26));
        table.setFillsViewportHeight(true);
        table.setShowHorizontalLines(true);
        table.setGridColor(new Color(0xE2E7EE));
        table.setSelectionBackground(new Color(0xDEEBFA));
        table.setSelectionForeground(new Color(0x132F51));
        table.getTableHeader().setReorderingAllowed(false);
        table.setPreferredScrollableViewportSize(new Dimension(100, 40));
        return table;
    }

    private static void widths(JTable table, int... widths) {
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
    }

    private static JLabel heading(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 14f));
        return label;
    }

    private static JPanel section(JLabel title, Component content) {
        JPanel panel = new JPanel(new BorderLayout(0, 7));
        panel.add(title, BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        return panel;
    }

    private static void place(JPanel body, JComponent content, int x, int y, int width, double wx, double wy) {
        body.add(content, new GridBagConstraints(x, y, width, 1, wx, wy, GridBagConstraints.CENTER,
                GridBagConstraints.BOTH, new Insets(14, x == 0 ? 0 : 16, 0, 0), 0, 0));
    }

    private static final class ResultRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                       boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focus, row, column);
            String result = value.toString();
            setText(Character.toUpperCase(result.charAt(0)) + result.substring(1));
            setForeground(switch (result) {
                case "pass" -> PASS;
                case "fail" -> FAIL;
                default -> NEUTRAL;
            });
            setFont(table.getFont().deriveFont(Font.BOLD));
            return this;
        }
    }
}
