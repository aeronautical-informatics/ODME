package odme.odmeeditor;

import odme.sampling.PairwiseCoverage.Cell;
import odme.sampling.PairwiseCoverage.Pair;
import odme.sampling.PairwiseCoverage.Result;
import odme.sampling.PairwiseCoverage.State;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.RowSorter.SortKey;
import javax.swing.SortOrder;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.io.IOException;
import java.text.ParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class PairwiseCoveragePanel extends JPanel {
    private final DatasetCoverage coverage;
    private DatasetCoverage.Selection selection;
    private final JSpinner buckets = new JSpinner(new SpinnerNumberModel(10, 2, 20, 1));
    private final JLabel summary = new JLabel();
    private final JLabel pairCount = new JLabel();
    private final PairTable pairs = new PairTable();
    private final JButton exclude = new JButton("Exclude pair…");
    private final JPanel pairList = new JPanel(new BorderLayout());
    private final JSplitPane split;
    private ExcludedPairsPanel exclusions;
    private final JPanel detail = new JPanel(new BorderLayout());
    private volatile PairwiseView cached;

    static final class Pairs extends AbstractTableModel {
        private static final String[] HEADERS = {"Parameter 1", "Parameter 2", "Covered", "Gaps", "Unreachable",
                "Coverage", "State", "Reason"};
        private final PairwiseView view;
        private final boolean details;

        Pairs(Result result) {
            this(new PairwiseView(result, new PairExclusions(Map.of(), List.of())), false);
        }

        Pairs(PairwiseView view, boolean details) {
            this.view = view;
            this.details = details;
        }

        String path(int row, int col) {
            Pair pair = view.ordered().get(row);
            return col == 0 ? pair.first().path() : pair.second().path();
        }

        boolean excluded(int row) { return row >= view.counted().pairs().size(); }
        @Override public int getRowCount() { return view.ordered().size(); }
        @Override public int getColumnCount() { return HEADERS.length; }
        @Override public String getColumnName(int col) { return HEADERS[col]; }
        @Override public Class<?> getColumnClass(int col) {
            return col < 2 || col >= 6 ? String.class : col == 5 ? Object.class : Integer.class;
        }
        @Override public Object getValueAt(int row, int col) {
            Pair pair = view.ordered().get(row);
            return switch (col) {
                case 0, 1 -> view.label(path(row, col));
                case 2 -> pair.covered();
                case 3 -> pair.gaps();
                case 4 -> pair.unreachable();
                case 5 -> !details && excluded(row) ? "Excluded" : pair.percent();
                case 6 -> excluded(row) ? "Excluded" : "Counted";
                case 7 -> view.reason(pair);
                default -> throw new IndexOutOfBoundsException();
            };
        }
    }

    private static final class PairTable extends JTable {
        PairTable() {
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                @Override protected void setValue(Object value) {
                    setText(value instanceof Double number ? percent(number) : String.valueOf(value));
                }
            });
        }

        void showRows(Pairs model) {
            setRowSorter(null);
            setModel(model);
            if (!model.details) {
                removeColumn(getColumnModel().getColumn(7));
                removeColumn(getColumnModel().getColumn(6));
            }
            // Keep the state as the primary key even when the user sorts a visible column.
            var sorter = new TableRowSorter<Pairs>(model) {
                @Override public void toggleSortOrder(int column) {
                    if (column == 6) return;
                    var keys = getSortKeys();
                    boolean reverse = keys.size() > 1 && keys.get(1).getColumn() == column
                            && keys.get(1).getSortOrder() == SortOrder.ASCENDING;
                    setSortKeys(List.of(new SortKey(6, SortOrder.ASCENDING),
                            new SortKey(column, reverse ? SortOrder.DESCENDING : SortOrder.ASCENDING)));
                }
            };
            sorter.setComparator(5, (a, b) -> a instanceof Double x && b instanceof Double y
                    ? Double.compare(x, y) : 0);
            setRowSorter(sorter);
            for (int i = 0; i < 2; i++) getColumnModel().getColumn(i).setPreferredWidth(model.details ? 160 : 300);
            if (model.details) getColumnModel().getColumn(7).setPreferredWidth(260);
        }

        @Override public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
            var component = super.prepareRenderer(renderer, row, column);
            var model = (Pairs) getModel();
            int index = convertRowIndexToModel(row);
            int field = convertColumnIndexToModel(column);
            if (model.excluded(index)) {
                component.setForeground(Color.DARK_GRAY);
                component.setBackground(isRowSelected(row) ? new Color(0xBDC6D2) : new Color(0xE2E5E9));
            } else if (!isRowSelected(row)) {
                component.setForeground(getForeground());
                component.setBackground(getBackground());
            }
            if (component instanceof JComponent cell) {
                cell.setToolTipText(field < 2 ? model.path(index, field)
                        : model.excluded(index) ? model.view.reason(model.view.ordered().get(index)) : null);
            }
            return component;
        }
    }

    static JPanel details(PairwiseView view) {
        var table = new PairTable();
        table.showRows(new Pairs(view, true));
        var panel = new JPanel(new BorderLayout());
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        if (view.counted().pairs().size() < view.all().pairs().size()) {
            var reason = new javax.swing.JTextArea(3, 40);
            reason.setEditable(false);
            reason.setLineWrap(true);
            reason.setWrapStyleWord(true);
            reason.setBorder(BorderFactory.createTitledBorder("Reason for selected exclusion"));
            table.getSelectionModel().addListSelectionListener(event -> {
                int row = table.getSelectedRow();
                reason.setText(row < 0 ? "" : view.reason(view.ordered().get(table.convertRowIndexToModel(row))));
                reason.setCaretPosition(0);
            });
            panel.add(new JScrollPane(reason), BorderLayout.NORTH);
        }
        var stale = view.exclusions().stream().filter(e -> !e.active()).toList();
        if (!stale.isEmpty()) panel.add(new ExcludedPairsPanel(stale, null, null), BorderLayout.SOUTH);
        return panel;
    }

    static String unreadableNotice(Result result) {
        return switch (result.unreadable()) {
            case 0 -> "";
            case 1 -> "  ·  1 scenario could not be read";
            default -> String.format(Locale.US, "  ·  %,d scenarios could not be read", result.unreadable());
        };
    }

    static String percent(double value) {
        return Double.isNaN(value) ? "-" : String.format(Locale.US, "%.1f%%", value);
    }

    PairwiseCoveragePanel(DatasetCoverage coverage) {
        super(new BorderLayout(6, 6));
        this.coverage = coverage;
        selection = coverage.selections().get(0);
        setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
        controls.add(new JLabel("Buckets per parameter"));
        controls.add(buckets);
        JButton calculate = new JButton("Calculate");
        controls.add(calculate);
        controls.add(exclude);
        exclude.addActionListener(e -> change(null, null, false));
        JPanel header = new JPanel(new BorderLayout());
        header.add(controls, BorderLayout.NORTH);
        header.add(summary, BorderLayout.CENTER);
        add(header, BorderLayout.NORTH);
        pairs.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            Pair pair = selectedPair();
            if (pair != null) showPair(pair);
        });
        pairList.add(pairCount, BorderLayout.NORTH);
        pairs.setPreferredScrollableViewportSize(new java.awt.Dimension(960, 12 * pairs.getRowHeight()));
        pairList.add(new JScrollPane(pairs), BorderLayout.CENTER);
        detail.setMinimumSize(new java.awt.Dimension(0, 130));
        split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, pairList, detail);
        split.setPreferredSize(new java.awt.Dimension(960, 620));
        add(split, BorderLayout.CENTER);
        add(new JLabel("Unreachable by constraint means that no valid point was found in at least 10,000 tries per cell."),
                BorderLayout.SOUTH);
        buckets.addChangeListener(e -> clear());
        calculate.addActionListener(e -> {
            try {
                int n = bucketCount();
                if (cached == null) {
                    BackgroundTaskRunner.run(this, "Pairwise Coverage", "Checking scenarios and searching reachable cells...",
                            () -> calculate(n), this::display);
                }
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Pairwise Coverage", JOptionPane.WARNING_MESSAGE);
            }
        });
        clear();
    }

    int bucketCount() {
        try {
            buckets.commitEdit();
            int value = (Integer) buckets.getValue();
            if (value < 2 || value > 20) throw new IllegalArgumentException("Use 2 to 20 buckets.");
            return value;
        } catch (ParseException ex) {
            throw new IllegalArgumentException("Enter a whole number from 2 to 20.", ex);
        }
    }

    void select(DatasetCoverage.Selection next) {
        selection = next;
        clear();
    }

    private PairwiseView calculate(int n) throws IOException {
        var settings = PairExclusions.load(selection.context().projectDirectory());
        return coverage.pairwise(selection, n, settings);
    }

    private void clear() {
        cached = null;
        pairCount.setText(" ");
        exclude.setEnabled(false);
        summary.setText("Calculate to compare every pair of ODD parameters.");
        pairs.showRows(new Pairs(new Result(List.of(), List.of(), 0)));
        showExclusions(List.of());
        detail.removeAll();
        detail.revalidate();
        detail.repaint();
    }

    private Pair selectedPair() {
        int row = pairs.getSelectedRow();
        if (row < 0 || cached == null) return null;
        return cached.ordered().get(pairs.convertRowIndexToModel(row));
    }

    private void change(PairExclusions.Key key, String previous, boolean remove) {
        try {
            var project = selection.context().projectDirectory();
            PairExclusions settings;
            if (remove) {
                settings = PairExclusions.remove(project, key);
            } else {
                var form = new ExcludedPairsPanel.Form(cached, selectedPair(), key, previous);
                if (!form.show(this)) return;
                String reason = form.reason.getText();
                settings = key == null ? PairExclusions.exclude(project, form.key(), reason)
                        : PairExclusions.edit(project, key, reason);
            }
            display(coverage.pairwise(selection, (Integer) buckets.getValue(), settings));
        } catch (IOException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Pair exclusions", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void showExclusions(List<PairwiseView.Exclusion> entries) {
        if (exclusions != null) {
            pairList.remove(exclusions);
            exclusions = null;
        }
        if (!entries.isEmpty()) {
            exclusions = new ExcludedPairsPanel(entries,
                    item -> change(item.key(), item.reason(), false),
                    item -> change(item.key(), item.reason(), true));
            pairList.add(exclusions, BorderLayout.SOUTH);
        }
        // Include the table header and exclusions without taking the grid's last scrollable rows.
        int wanted = pairList.getPreferredSize().height + split.getInsets().top;
        int available = split.getHeight() - split.getDividerSize() - detail.getMinimumSize().height;
        split.setDividerLocation(available > 0 ? Math.min(wanted, available) : wanted);
        pairList.revalidate();
        pairList.repaint();
    }

    static String summaryText(PairwiseView view) {
        Result result = view.counted();
        return String.format(Locale.US, "%s  ·  %,d of %,d reachable cells  ·  %,d unreachable  ·  "
                        + "%,d scenarios outside the ODD not counted", percent(result.percent()),
                result.covered(), result.reachable(), result.unreachable(), result.outside())
                + unreadableNotice(result) + view.exclusionNotice();
    }

    void display(PairwiseView view) {
        if (cached == view) return;
        Pair selected = selectedPair();
        pairs.clearSelection();
        cached = view;
        exclude.setEnabled(view.all().parameters().size() >= 2);
        int count = view.ordered().size();
        pairCount.setText(count + (count == 1 ? " pair" : " pairs") + ", weakest first");
        summary.setText(summaryText(view));
        pairs.showRows(new Pairs(view, false));
        showExclusions(view.exclusions());
        if (!view.ordered().isEmpty()) {
            int row = selected == null ? 0 : view.ordered().indexOf(selected);
            row = Math.max(row, 0);
            pairs.setRowSelectionInterval(row, row);
            pairs.scrollRectToVisible(pairs.getCellRect(row, 0, true));
        } else {
            detail.removeAll();
            detail.add(new JLabel("Pairwise coverage requires at least two parameters.", JLabel.CENTER));
        }
        if (!view.warnings().isEmpty()) {
            JOptionPane.showMessageDialog(this, String.join("\n", view.warnings()),
                    "Invalid exclusions in coverage.json", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void showPair(Pair pair) {
        detail.removeAll();
        var x = pair.first();
        var y = pair.second();
        var model = (Pairs) pairs.getModel();
        String xName = model.view.label(x.path());
        String yName = model.view.label(y.path());
        String paths = x.path() + " × " + y.path();
        var title = new JLabel(xName + " × " + yName);
        title.setFont(title.getFont().deriveFont(java.awt.Font.BOLD));
        title.setToolTipText(paths);
        var axes = new JLabel("Columns: " + xName + "     Rows: " + yName);
        axes.setToolTipText(paths);
        var heading = new JPanel(new BorderLayout());
        heading.add(title, BorderLayout.NORTH);
        heading.add(axes, BorderLayout.SOUTH);
        detail.add(heading, BorderLayout.NORTH);
        var grid = new JTable(new AbstractTableModel() {
            @Override public int getRowCount() { return y.buckets().size(); }
            @Override public int getColumnCount() { return x.buckets().size() + 1; }
            @Override public String getColumnName(int col) {
                return col == 0 ? "Rows / Columns" : x.buckets().get(col - 1).label();
            }
            @Override public Object getValueAt(int row, int col) {
                return col == 0 ? y.buckets().get(row).label() : pair.cell(col - 1, row);
            }
        });
        grid.getTableHeader().setReorderingAllowed(false);
        grid.setRowSelectionAllowed(false);
        grid.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        grid.setRowHeight(26);
        int max = pair.cells().stream().mapToInt(Cell::count).max().orElse(0);
        var renderer = new HeatCell(pair, max);
        for (int col = 0; col < grid.getColumnCount(); col++) {
            var column = grid.getColumnModel().getColumn(col);
            int width = grid.getFontMetrics(grid.getFont()).stringWidth(grid.getColumnName(col)) + 24;
            if (col == 0) {
                for (var bucket : y.buckets()) {
                    width = Math.max(width, grid.getFontMetrics(grid.getFont()).stringWidth(bucket.label()) + 20);
                }
            } else column.setCellRenderer(renderer);
            column.setPreferredWidth(Math.max(width, 70));
        }
        detail.add(new JScrollPane(grid), BorderLayout.CENTER);
        detail.add(new JLabel("Green = covered (darker for more scenarios)     Red = gap     Grey hatching = unreachable"
                + "     Number = scenarios in this cell"),
                BorderLayout.SOUTH);
        detail.revalidate();
        detail.repaint();
    }

    private static final class HeatCell extends DefaultTableCellRenderer {
        private final Pair pair;
        private final int maximum;
        private boolean hatched;

        HeatCell(Pair pair, int maximum) {
            this.pair = pair;
            this.maximum = maximum;
            setHorizontalAlignment(CENTER);
        }

        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                                  boolean focus, int row, int col) {
            Cell cell = (Cell) value;
            hatched = cell.state() == State.UNREACHABLE;
            super.getTableCellRendererComponent(table, hatched ? "" : cell.count(), false, false, row, col);
            double shade = Math.log1p(cell.count()) / Math.log1p(Math.max(2, maximum));
            setBackground(switch (cell.state()) {
                case GAP -> new Color(0xFFB4AE);
                case UNREACHABLE -> new Color(0xE2E5E9);
                case COVERED -> new Color(196 - (int) (188 * shade), 242 - (int) (144 * shade),
                        211 - (int) (151 * shade));
            });
            setForeground(shade > .60 ? Color.WHITE : Color.BLACK);
            setToolTipText(pair.first().path() + " " + pair.first().buckets().get(col - 1).label() + " × "
                    + pair.second().path() + " " + pair.second().buckets().get(row).label()
                    + " · " + cell.count() + " scenarios"
                    + (hatched ? " · " + cell.reason() : ""));
            return this;
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (hatched) {
                g.setColor(new Color(0xA6AEB9));
                for (int i = -getHeight(); i < getWidth(); i += 8) g.drawLine(i, getHeight(), i + getHeight(), 0);
            }
        }
    }
}
