package odme.odmeeditor;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.table.*;

/** Coverage Estimate buckets with a visual guide to local scenario density. */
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
                + "Red means empty. Yellow means few nearby scenarios. Green means as many nearby\n"
                + "as an even spread would give, or more. Nearby values across bucket edges count too.\n"
                + "Integer buckets use one colour based on their count relative to the row average.\n"
                + "Shading is a visual aid only and does not change coverage values.\n"
                + "Hover over a bucket for its range and scenario count.\n"
                + "Covered shows occupied buckets / total buckets. Each row measures one parameter.",
                "All parameters help", JOptionPane.INFORMATION_MESSAGE));
        JTable table = new JTable(model) {
            @Override public String getToolTipText(java.awt.event.MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int column = columnAtPoint(event.getPoint());
                if (row < 0 || column < 0) return null;
                var data = ((Strip) getModel().getValueAt(convertRowIndexToModel(row), 2)).row;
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
        // Keep one renderer per model row so scrolling reuses the computed colours.
        table.getColumnModel().getColumn(2).setCellRenderer((t, value, selected, focused, row, col) -> (Strip) value);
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
                                    format(d.min()) + " – " + format(d.max()), new Strip(row),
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

    private static Color colour(double ratio) {
        if (ratio <= 0.25) return FAR;
        if (ratio >= 1) return AT_SAMPLE;
        double fraction = (ratio - 0.25) / 0.75;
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
            add(new JLabel("covered: few scenarios nearby → many scenarios nearby", swatch(FAR, AT_SAMPLE, 60), JLabel.LEFT));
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
        private BufferedImage cached;

        Strip(StructuralCoverageSupport.BinMapRow row) {
            this.row = row;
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
            if (getWidth() <= 0 || getHeight() <= 8) return;
            if (cached == null || cached.getWidth() != getWidth()) {
                cached = render(getWidth());
            }
            g.drawImage(cached, 0, 4, getWidth(), getHeight() - 8, null);
        }

        // A single scanline is enough regardless of the row height. Transparent pixels leave light gaps.
        private BufferedImage render(int width) {
            BufferedImage image = new BufferedImage(width, 1, BufferedImage.TYPE_INT_ARGB);
            Rectangle[] cells = cells(row, width);
            boolean integer = "int".equals(row.definition().type());
            double average = Arrays.stream(row.counts()).average().orElse(0);
            double[] values = integer ? new double[0] : row.binValues().stream()
                    .flatMapToDouble(bucket -> bucket.stream().mapToDouble(Double::doubleValue)).toArray();
            double min = row.definition().min();
            double range = row.definition().max() - min;
            for (int i = 0; i < cells.length; i++) {
                Rectangle cell = cells[i];
                int count = row.counts()[i];
                int end = Math.min(width, cell.x + cell.width);
                if (count == 0 || integer) {
                    int rgb = (count == 0 ? EMPTY : colour(count / average)).getRGB();
                    for (int x = cell.x; x < end; x++) image.setRGB(x, 0, rgb);
                    continue;
                }

                var bin = row.bins().get(i);
                double span = bin.upper() - bin.lower();
                double h = Math.max(span / 2, 0.04 * range);
                for (int x = cell.x; x < end; x++) {
                    // Evaluate both edges so adjacent buckets share the same position at their border.
                    double position = bin.lower() + span * (x - cell.x) / (cell.width - 1);
                    double nearby = 0;
                    for (double value : values) {
                        nearby += Math.max(0, 1 - Math.abs(position - value) / h);
                    }
                    double area = triangleArea(row.definition().max() - position, h)
                            - triangleArea(min - position, h);
                    double expected = values.length * area / range;
                    image.setRGB(x, 0, colour(expected > 0 ? nearby / expected : 0).getRGB());
                }
            }
            return image;
        }

        // Integral of the unit-height triangle from its centre to an offset, clipped at either tip.
        private static double triangleArea(double offset, double h) {
            double length = Math.min(Math.abs(offset), h);
            return Math.copySign(length * (1 - 0.5 * length / h), offset);
        }
    }
}
