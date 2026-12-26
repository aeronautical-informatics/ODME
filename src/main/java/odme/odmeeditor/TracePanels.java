package odme.odmeeditor;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

/** Two read-only views. Each worker receives its own copy of the current editing session. */
final class TracePanels {
    private static final Color GAP = new Color(255, 222, 178);
    private static final Color LINK = new Color(211, 235, 255);
    private static final Color COMPLETE = new Color(202, 238, 213);
    private static final Color TOTAL = new Color(232, 237, 244);
    private final Path folder;
    private final String project;
    private final OperationalScenarios data;
    private final TraceRefresh refresh = new TraceRefresh();
    private SwingWorker<?, ?> running;
    final JPanel matrix = new JPanel(new BorderLayout(6, 6));
    final JPanel checks = new JPanel(new BorderLayout(6, 6));
    private final JButton run = new JButton("Run checks");

    TracePanels(Path folder, String project, OperationalScenarios data) {
        this.folder = folder;
        this.project = project;
        this.data = data;
        matrix.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 10));
        checks.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 10));
        run.addActionListener(e -> select(checks));
    }

    void select(Component tab) {
        long request = refresh.begin();
        if (running != null) running.cancel(true);
        if (tab != matrix && tab != checks) return;
        var panel = (JPanel) tab;
        panel.removeAll();
        panel.add(new JLabel(tab == matrix ? "Reading dynamic scenarios…" : "Running trace checks…",
                SwingConstants.CENTER), BorderLayout.CENTER);
        if (tab == checks) panel.add(actions(run), BorderLayout.SOUTH);
        panel.revalidate();
        panel.repaint();
        OperationalScenarios snapshot;
        try {
            snapshot = data.snapshot();
        } catch (Exception ex) {
            error(panel, ex);
            return;
        }
        var worker = new SwingWorker<Runnable, Void>() {
            @Override protected Runnable doInBackground() throws Exception {
                if (tab == matrix) {
                    var table = TraceMatrix.build(snapshot, DynamicScenarios.scan(folder, ScenarioCatalog.load(folder)));
                    return () -> showMatrix(table);
                }
                long start = System.nanoTime();
                var result = TraceChecks.run(folder, project, snapshot);
                long millis = (System.nanoTime() - start) / 1_000_000;
                return () -> showChecks(result, millis);
            }

            @Override protected void done() {
                if (isCancelled()) return;
                refresh.publish(request, () -> {
                    try {
                        get().run();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        error(panel, ex);
                    } catch (ExecutionException ex) {
                        error(panel, ex.getCause());
                    }
                });
            }
        };
        running = worker;
        worker.execute();
    }

    private static void error(JPanel panel, Throwable failure) {
        panel.removeAll();
        panel.add(new JLabel("Could not read scenarios. " + failure.getMessage()), BorderLayout.CENTER);
        panel.revalidate();
        panel.repaint();
    }

    private static JPanel actions(JButton... buttons) {
        var panel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        for (var button : buttons) panel.add(button);
        return panel;
    }

    private FileExport exportDialog(Component parent) {
        var dialog = FileExport.dialog(parent);
        return new FileExport(name -> {
            Path selected = dialog.select().apply(name);
            if (selected == null) return null;
            try {
                if (!TraceExports.insideProject(folder, selected)) return selected;
                dialog.error().accept("Choose an export location outside the project folder.");
            } catch (java.io.IOException ex) {
                dialog.error().accept("Could not check the export location. " + ex.getMessage());
            }
            return null;
        }, dialog.replace(), dialog.success(), dialog.error());
    }

    static JScrollPane matrixTable(TraceMatrix view) {
        var model = new AbstractTableModel() {
            @Override public int getRowCount() { return view.rows().size(); }
            @Override public int getColumnCount() { return view.headers().size(); }
            @Override public String getColumnName(int col) { return view.headers().get(col); }
            @Override public Object getValueAt(int row, int col) { return view.rows().get(row).get(col); }
        };
        var body = new JTable(model);
        var fixed = new JTable(model);
        body.removeColumn(body.getColumnModel().getColumn(0));
        while (fixed.getColumnCount() > 1) fixed.removeColumn(fixed.getColumnModel().getColumn(1));
        fixed.setPreferredScrollableViewportSize(new Dimension(275, 0));
        for (var table : new JTable[]{body, fixed}) {
            table.setRowHeight(30);
            table.setRowSelectionAllowed(false);
            table.setFocusable(false);
            table.getTableHeader().setReorderingAllowed(false);
            var cells = new MatrixCell(view);
            table.setDefaultRenderer(Object.class, cells);
            table.getTableHeader().setDefaultRenderer(cells);
            table.getTableHeader().setPreferredSize(new Dimension(0, 30));
        }
        body.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for (int i = 0; i < body.getColumnCount(); i++) {
            var column = body.getColumnModel().getColumn(i);
            int min = column.getModelIndex() == view.treeColumn() ? 235 : 72;
            int width = body.getFontMetrics(body.getFont()).stringWidth(column.getHeaderValue().toString());
            column.setPreferredWidth(Math.max(min, width + 30));
        }
        var scroll = new JScrollPane(body);
        scroll.setRowHeaderView(fixed);
        scroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, fixed.getTableHeader());
        return scroll;
    }

    private void showMatrix(TraceMatrix view) {
        var export = new JButton("Export CSV…");
        export.addActionListener(e -> exportDialog(matrix).save("traceability_matrix.csv",
                FileExport.utf8(TraceExports.csv(view))));
        matrix.removeAll();
        matrix.add(matrixTable(view), BorderLayout.CENTER);
        matrix.add(actions(export), BorderLayout.SOUTH);
        matrix.revalidate();
        matrix.repaint();
    }

    private static final class MatrixCell extends DefaultTableCellRenderer {
        private final TraceMatrix view;

        MatrixCell(TraceMatrix view) { this.view = view; }

        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                                  boolean focus, int row, int column) {
            int col = table.convertColumnIndexToModel(column);
            super.getTableCellRendererComponent(table, value, false, false, row, column);
            boolean heading = row < 0 || row == view.rows().size() - 1;
            boolean linked = col > 0 && col < view.treeColumn() && TraceMatrix.LINK.equals(value);
            setFont(table.getFont().deriveFont(heading || linked ? Font.BOLD : Font.PLAIN));
            setBackground(view.gap(row, col) ? GAP : linked ? LINK : heading ? TOTAL : table.getBackground());
            setHorizontalAlignment(col == 0 || col == view.treeColumn() ? LEFT : CENTER);
            setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
            String tip = view.tips().get(col);
            if (tip.isEmpty()) setToolTipText(value.toString());
            else setToolTipText("<html><body style='width:280px'>" + tip.replace("&", "&amp;")
                    .replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>") + "</body></html>");
            return this;
        }
    }

    private void showChecks(TraceChecks report, long millis) {
        var model = new AbstractTableModel() {
            private final String[] headers = {"Check", "Result", "Note"};
            @Override public int getRowCount() { return report.rows().size(); }
            @Override public int getColumnCount() { return headers.length; }
            @Override public String getColumnName(int column) { return headers[column]; }
            @Override public Object getValueAt(int row, int column) {
                var check = report.rows().get(row);
                return switch (column) {
                    case 0 -> check.number() + ". " + check.name();
                    case 1 -> check.result();
                    default -> check.note();
                };
            }
        };
        var table = new JTable(model) {
            @Override public void doLayout() {
                super.doLayout();
                for (int row = 0; row < getRowCount(); row++) {
                    int height = 45;
                    for (int col : new int[]{0, 2}) {
                        var cell = prepareRenderer(getCellRenderer(row, col), row, col);
                        cell.setSize(Math.max(1, getCellRect(row, col, false).width), Short.MAX_VALUE);
                        height = Math.max(height, cell.getPreferredSize().height + getRowMargin());
                    }
                    if (height != getRowHeight(row)) setRowHeight(row, height);
                }
            }
        };
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultRenderer(Object.class, new WrappedText());
        table.getColumnModel().getColumn(0).setPreferredWidth(470);
        table.getColumnModel().getColumn(2).setPreferredWidth(425);
        var result = table.getColumnModel().getColumn(1);
        result.setMinWidth(118);
        result.setMaxWidth(145);
        result.setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                                                                      boolean focus, int row, int col) {
                super.getTableCellRendererComponent(t, value, false, false, row, col);
                var check = report.rows().get(row);
                setBackground(check.total() == 0 ? t.getBackground() : check.complete() ? COMPLETE : GAP);
                setHorizontalAlignment(CENTER);
                return this;
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (row >= 0 && e.getClickCount() == 2) showCases(report.rows().get(row));
            }
        });
        table.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openCases");
        table.getActionMap().put("openCases", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                int row = table.getSelectedRow();
                if (row >= 0) showCases(report.rows().get(row));
            }
        });
        var export = new JButton("Export checks…");
        export.addActionListener(e -> exportDialog(checks).save("trace_checks.xml",
                out -> TraceExports.xml(report, project, Instant.now(), out)));
        var footer = new JPanel(new BorderLayout());
        footer.add(new JLabel("Green: complete. Orange: open or intended exception."), BorderLayout.WEST);
        footer.add(actions(run, export), BorderLayout.EAST);
        String status = report.error().isEmpty() ? "Double-click a check or press Enter to see open cases.   "
                + millis + " ms" : report.error();
        var message = new JLabel(status);
        message.setToolTipText(status);
        checks.removeAll();
        checks.add(message, BorderLayout.NORTH);
        checks.add(new JScrollPane(table), BorderLayout.CENTER);
        checks.add(footer, BorderLayout.SOUTH);
        checks.revalidate();
        checks.repaint();
    }

    private void showCases(TraceChecks.Check check) {
        if (check.open().isEmpty()) {
            JOptionPane.showMessageDialog(checks, check.note().equals("Unavailable")
                    ? "This check is unavailable." : "No open cases.", check.name(), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        var text = new JTextArea(check.open().stream().map(c -> c.name() + " — " + c.reason())
                .collect(Collectors.joining("\n")), Math.min(20, check.open().size() + 2), 64);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setCaretPosition(0);
        JOptionPane.showMessageDialog(checks, new JScrollPane(text), check.name(), JOptionPane.INFORMATION_MESSAGE);
    }

    private static final class WrappedText extends JTextArea implements TableCellRenderer {
        WrappedText() {
            setLineWrap(true);
            setWrapStyleWord(true);
            setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        }

        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                                  boolean focus, int row, int col) {
            setText(value.toString());
            setFont(table.getFont());
            setForeground(selected ? table.getSelectionForeground() : table.getForeground());
            setBackground(selected ? table.getSelectionBackground() : table.getBackground());
            return this;
        }
    }
}
