package odme.odmeeditor;

import java.awt.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.table.*;

/** One solid cell per Coverage Estimate bucket, shaded by its count relative to the row mean. */
final class CoverageMapOverviewPanel extends JPanel {
    static final Color EMPTY = new Color(0xB91C1C);
    static final Color AT_SAMPLE = new Color(0x15803D);
    static final Color FAR = new Color(0xFACC15);

    private final JLabel status = new JLabel("Click Calculate all parameters to show the project scenario set.");
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Parameter · entity (full ODD path in tooltip)", "Range", "Coverage map: one cell per bucket", "Covered", "Samples"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };

    private StructuralCoverageSupport.CoverageContext context;

    void select(StructuralCoverageSupport.CoverageContext next) {
        context = next;
        model.setRowCount(0);
        status.setText("Click Calculate all parameters to show the selected scenarios.");
    }

    CoverageMapOverviewPanel(StructuralCoverageSupport.CoverageContext initial,
                             Supplier<List<StructuralCoverageSupport.ParameterSelectionRow>> binSettings) {
        super(new BorderLayout(8, 8));
        context = initial;
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton calculate = new JButton("Calculate all parameters");
        controls.add(calculate);
        JButton help = new JButton("?");
        controls.add(help);
        help.addActionListener(event -> JOptionPane.showMessageDialog(this,
                "Each row uses the same buckets as Coverage Estimate, with the weakest coverage first.\n"
                + "Red means empty. Covered buckets shade from yellow for few scenarios to green at\n"
                + "the row average or more. The average includes empty buckets.\n"
                + "Numbers show scenarios per bucket when they fit. Hover for the range and count.\n"
                + "Covered shows occupied buckets / total buckets. Each row measures one parameter.",
                "All parameters help", JOptionPane.INFORMATION_MESSAGE));
        JTable table = new JTable(model) {
            @Override public String getToolTipText(java.awt.event.MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int column = columnAtPoint(event.getPoint());
                if (row < 0 || column < 0) return null;
                var data = (StructuralCoverageSupport.BinMapRow) getModel().getValueAt(convertRowIndexToModel(row), 2);
                if (convertColumnIndexToModel(column) == 0) return data.definition().pathDisplay();
                if (convertColumnIndexToModel(column) == 2) {
                    Rectangle cell = getCellRect(row, column, false);
                    return Strip.tooltip(data, cell.width, event.getX() - cell.x);
                }
                return null;
            }

            @Override public boolean getScrollableTracksViewportWidth() {
                return getParent() != null && getParent().getWidth() >= getMinimumSize().width;
            }
        };
        table.setRowHeight(40);
        table.setShowGrid(false);
        table.setToolTipText("");
        table.getColumnModel().getColumn(0).setMinWidth(170);
        table.getColumnModel().getColumn(1).setMinWidth(90);
        table.getColumnModel().getColumn(3).setMinWidth(80);
        table.getColumnModel().getColumn(4).setMinWidth(70);
        table.getColumnModel().getColumn(0).setPreferredWidth(380);
        table.getColumnModel().getColumn(1).setPreferredWidth(110);
        table.getColumnModel().getColumn(2).setPreferredWidth(520);
        table.getColumnModel().getColumn(3).setPreferredWidth(100);
        table.getColumnModel().getColumn(4).setPreferredWidth(80);
        table.getColumnModel().getColumn(2).setCellRenderer((t, value, selected, focused, row, col) ->
                new Strip((StructuralCoverageSupport.BinMapRow) value));
        JPanel header = new JPanel(new BorderLayout());
        header.add(controls, BorderLayout.NORTH);
        header.add(new Legend(), BorderLayout.SOUTH);
        add(header, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        calculate.addActionListener(event -> {
            List<StructuralCoverageSupport.ParameterSelectionRow> settings;
            try {
                settings = binSettings.get();
            } catch (IllegalArgumentException error) {
                status.setText("Invalid bin settings: " + error.getMessage());
                return;
            }
            calculate.setEnabled(false);
            status.setText("Calculating all parameters...");
            BackgroundTaskRunner.run(this, "Parameter Coverage Map", "Loading scenarios and counting samples per bin...",
                    () -> StructuralCoverageSupport.analyzeBinCoverageMaps(context, settings),
                    rows -> {
                        List<StructuralCoverageSupport.BinMapRow> sorted = new ArrayList<>(rows);
                        sorted.sort(Comparator.comparingDouble(StructuralCoverageSupport.BinMapRow::coveredFraction));
                        model.setRowCount(0);
                        int covered = 0, total = 0;
                        int maxBins = 0;
                        for (var row : sorted) {
                            var d = row.definition();
                            covered += row.coveredBins();
                            total += row.bins().size();
                            maxBins = Math.max(maxBins, row.bins().size());
                            model.addRow(new Object[]{d.variableName() + "  ·  " + lastSegment(d.pathDisplay()),
                                    format(d.min()) + " – " + format(d.max()), row,
                                    row.coveredBins() + " / " + row.bins().size(), row.sampleCount()});
                        }
                        var map = table.getColumnModel().getColumn(2);
                        map.setMinWidth(9 + Strip.PITCH * maxBins);
                        map.setPreferredWidth(Math.max(520, map.getMinWidth()));
                        table.revalidate();
                        status.setText(context.projectName() + " • " + rows.size() + " numeric parameters • "
                                + covered + " of " + total + " bins covered • bins from the Coverage Estimate tab");
                        calculate.setEnabled(true);
                    }, error -> {
                        status.setText("Calculation failed: " + error.getMessage());
                        calculate.setEnabled(true);
                    });
        });
    }

    static String lastSegment(String pathDisplay) {
        String[] segments = pathDisplay.split(" > ");
        return segments[segments.length - 1].trim();
    }

    private static String format(double value) {
        if (Math.abs(value - Math.rint(value)) < 1e-9) {
            return String.format(java.util.Locale.US, "%.0f", value);
        }
        return String.format(java.util.Locale.US, "%.2f", value);
    }

    static Color colour(int count, double average) {
        if (count == 0) return EMPTY;
        double fraction = Math.min(1, count / average);
        return new Color(blend(FAR.getRed(), AT_SAMPLE.getRed(), fraction),
                blend(FAR.getGreen(), AT_SAMPLE.getGreen(), fraction),
                blend(FAR.getBlue(), AT_SAMPLE.getBlue(), fraction));
    }

    private static int blend(int from, int to, double fraction) {
        return (int) Math.round(from + fraction * (to - from));
    }

    private static final class Legend extends JPanel {
        Legend() {
            super(new FlowLayout(FlowLayout.LEFT, 10, 4));
            add(new JLabel("empty bucket", swatch(EMPTY, EMPTY, 28), JLabel.LEFT));
            add(new JLabel("covered: few scenarios → average of the row or more", swatch(FAR, AT_SAMPLE, 60), JLabel.LEFT));
            add(new JLabel("Number = scenarios in the bucket"));
        }

        private static Icon swatch(Color left, Color right, int width) {
            return new Icon() {
                public int getIconWidth() { return width; }
                public int getIconHeight() { return 14; }
                public void paintIcon(Component c, Graphics g, int x, int y) {
                    Graphics2D copy = (Graphics2D) g.create();
                    copy.setPaint(new GradientPaint(x, y, left, x + width, y, right));
                    copy.fillRect(x, y, width, getIconHeight());
                    copy.dispose();
                }
            };
        }
    }

    static final class Strip extends JComponent {
        private static final int PITCH = 5; // Four pixels of colour plus a light gap.
        private final StructuralCoverageSupport.BinMapRow row;

        Strip(StructuralCoverageSupport.BinMapRow row) {
            this.row = row;
            setFont(UIManager.getFont("Table.font").deriveFont(11f));
        }

        // Preserve the ODD scale and gaps between custom ranges. Reserve space for narrow cells at either end.
        static Rectangle[] cells(StructuralCoverageSupport.BinMapRow row, int width) {
            boolean integer = "int".equals(row.definition().type());
            double min = integer ? Math.ceil(row.definition().min()) : row.definition().min();
            double max = integer ? Math.floor(row.definition().max()) + 1 : row.definition().max();
            int n = row.bins().size();
            int pixels = Math.max(n * PITCH, width - 8);
            double scale = max > min ? pixels / (max - min) : 0;
            Rectangle[] result = new Rectangle[n];
            int next = 0;
            for (int i = 0; i < n; i++) {
                var bin = row.bins().get(i);
                int limit = pixels - (n - i - 1) * PITCH;
                int start = (int) Math.round((bin.lower() - min) * scale);
                int end = (int) Math.round((bin.upper() + (integer ? 1 : 0) - min) * scale);
                start = Math.max(next, Math.min(start, limit - PITCH));
                next = Math.max(start + PITCH, Math.min(end, limit));
                result[i] = new Rectangle(4 + start, 0, next - start - 1, 1);
            }
            return result;
        }

        static String tooltip(StructuralCoverageSupport.BinMapRow row, int width, int x) {
            Rectangle[] cells = cells(row, width);
            for (int i = 0; i < cells.length; i++) {
                if (cells[i].contains(x, 0)) {
                    int count = row.counts()[i];
                    return row.bins().get(i).label("int".equals(row.definition().type()))
                            + " · " + count + (count == 1 ? " scenario" : " scenarios");
                }
            }
            return null;
        }

        @Override protected void paintComponent(Graphics g) {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, getWidth(), getHeight());
            Rectangle[] cells = cells(row, getWidth());
            double average = java.util.Arrays.stream(row.counts()).average().orElse(0);
            FontMetrics metrics = g.getFontMetrics();
            int height = getHeight() - 8;
            boolean numbers = metrics.getHeight() <= height;
            int last = cells.length - 1;
            var bins = row.bins();
            boolean shortTail = last > 0 && bins.get(last).upper() - bins.get(last).lower()
                    < bins.get(last - 1).upper() - bins.get(last - 1).lower();
            int[] widths = new int[cells.length];
            for (int i = 0; i < cells.length; i++) {
                widths[i] = metrics.stringWidth(Integer.toString(row.counts()[i]));
                if (widths[i] + 4 > cells[i].width && !(i == last && shortTail)) {
                    numbers = false;
                }
            }
            for (int i = 0; i < cells.length; i++) {
                Rectangle cell = cells[i];
                Color fill = colour(row.counts()[i], average);
                g.setColor(fill);
                g.fillRect(cell.x, 4, cell.width, height);
                if (numbers && widths[i] + 4 <= cell.width) {
                    g.setColor(fill.getGreen() > 137 ? Color.BLACK : Color.WHITE);
                    g.drawString(Integer.toString(row.counts()[i]), cell.x + (cell.width - widths[i]) / 2,
                            (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
                }
            }
        }
    }
}
