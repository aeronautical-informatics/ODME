package odme.odmeeditor;

import odme.sampling.PairwiseCoverage;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.border.Border;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class StructuralCoverageDialog extends JDialog {

    private final StructuralCoverageSupport.CoverageContext context;
    private final DatasetCoverage coverage;
    private final JComboBox<DatasetCoverage.Selection> selector;
    private final PairwiseCoveragePanel pairwise;
    private final BucketWidths bucketWidths;
    private final JTable parameterTable;
    private final DefaultTableModel parameterModel;

    private StructuralCoverageDialog(JFrame parent, DatasetCoverage coverage) {
        super(parent, "Estimate Coverage Configuration", true);
        this.coverage = coverage;
        context = coverage.selections().get(0).context();

        setLayout(new BorderLayout(10, 10));

        JTextArea instructions = new JTextArea(
                "The table below shows numeric ODD parameters with variable ranges. "
                        + "\"Bin Size\" creates uniform bins across the ODD range. "
                        + "\"Custom Bins\" overrides Bin Size. For integers, size counts whole values and both endpoints "
                        + "are included (0-2;3-5). Other ranges exclude the upper edge except in the last bin (0-2;2-5).");
        instructions.setEditable(false);
        instructions.setOpaque(false);
        instructions.setLineWrap(true);
        instructions.setWrapStyleWord(true);
        instructions.setBorder(BorderFactory.createEmptyBorder(10, 10, 0, 10));

        selector = new JComboBox<>(coverage.selections().toArray(DatasetCoverage.Selection[]::new));
        var label = new JLabel("Data set");
        label.setLabelFor(selector);
        var controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        controls.add(label);
        controls.add(selector);
        var infoLabel = new JLabel();
        showSelection(infoLabel);
        var selectionBar = new JPanel(new BorderLayout());
        selectionBar.add(controls, BorderLayout.WEST);
        selectionBar.add(infoLabel, BorderLayout.CENTER);
        selectionBar.add(new JLabel("Project: " + context.projectName() + "  "), BorderLayout.EAST);

        JPanel topPanel = new JPanel();
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
        selectionBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        instructions.setAlignmentX(Component.LEFT_ALIGNMENT);
        topPanel.add(selectionBar);
        topPanel.add(instructions);
        add(topPanel, BorderLayout.NORTH);

        String[] columns = {"ODD Path", "Variable", "Type", "Lower", "Upper", "Bin Size", "Custom Bins"};
        parameterModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column >= 5;
            }
        };

        bucketWidths = new BucketWidths(context);
        if (bucketWidths.ignoredEntries()) {
            JOptionPane.showMessageDialog(parent, "Some saved bucket widths are invalid or no longer apply. Defaults used.",
                    "Coverage settings", JOptionPane.WARNING_MESSAGE);
        }
        for (StructuralCoverageSupport.ParameterSelectionRow row : bucketWidths.rows()) {
            parameterModel.addRow(new Object[]{
                    row.pathDisplay(),
                    row.variableName(),
                    row.type(),
                    formatNumber(row.min()),
                    formatNumber(row.max()),
                    row.binSize(),
                    row.customBins()
            });
        }

        parameterTable = new JTable(parameterModel);
        parameterTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var sorter = new TableRowSorter<>(parameterModel);
        parameterTable.setRowSorter(sorter);
        parameterTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        JScrollPane tableScroll = new JScrollPane(parameterTable);
        tableScroll.setPreferredSize(new Dimension(980, 420));
        JTabbedPane coverageTabs = new JTabbedPane();
        coverageTabs.addTab("Coverage Estimate", tableScroll);
        var selectMap = addCoverageMap(coverageTabs, context, this::selectionRows);
        pairwise = new PairwiseCoveragePanel(coverage);
        selector.addActionListener(event -> {
            if (parameterTable.isEditing()) parameterTable.getCellEditor().stopCellEditing();
            var selection = showSelection(infoLabel);
            var next = selection.context();
            // Hide omitted branches without discarding edited rows or their custom bins.
            sorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
                @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                    return next.parameterDefinitions().contains(context.parameterDefinitions().get(entry.getIdentifier()));
                }
            });
            selectMap.accept(next);
            pairwise.select(selection);
        });
        coverageTabs.addTab("Pairwise Coverage", pairwise);
        coverageTabs.addChangeListener(e -> instructions.setVisible(coverageTabs.getSelectedComponent() != pairwise));
        add(coverageTabs, BorderLayout.CENTER);

        JPanel bottomPanel = new JPanel(new BorderLayout());
        if (context.parameterDefinitions().isEmpty()) {
            JLabel emptyLabel = new JLabel(
                    "No numeric ODD parameters with variable ranges were found. Coverage can still be estimated from pruning options.",
                    SwingConstants.CENTER
            );
            emptyLabel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
            bottomPanel.add(emptyLabel, BorderLayout.NORTH);
        }

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton calculateButton = new JButton("Calculate Coverage");
        calculateButton.addActionListener(e -> calculateCoverage());
        JButton closeButton = new JButton("Close");
        closeButton.addActionListener(e -> dispose());
        buttons.add(calculateButton);
        buttons.add(closeButton);
        bottomPanel.add(buttons, BorderLayout.SOUTH);
        add(bottomPanel, BorderLayout.SOUTH);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        fitToScreen(this, new Dimension(1100, 720));
    }

    static Consumer<StructuralCoverageSupport.CoverageContext> addCoverageMap(
            JTabbedPane tabs, StructuralCoverageSupport.CoverageContext context,
            Supplier<List<StructuralCoverageSupport.ParameterSelectionRow>> settings) {
        var overview = new CoverageMapOverviewPanel(context, settings);
        if (!HiddenFunction.ADVANCED_COVERAGE_MAPS.isVisible()) {
            tabs.addTab("Parameter Coverage Map", overview);
            return overview::select;
        }

        var mapTabs = new JTabbedPane();
        var kernel = new KernelCoverageMapOverviewPanel(context);
        var single = new ParameterCoverageMapPanel(context);
        mapTabs.addTab("All parameters", overview);
        mapTabs.addTab("Advanced: all parameters", kernel);
        mapTabs.addTab("Advanced: single parameter", single);
        tabs.addTab("Parameter Coverage Map", mapTabs);
        return next -> {
            overview.select(next);
            kernel.select(next);
            single.select(next);
        };
    }

    @Override public void dispose() {
        if (isDisplayable()) {
            try {
                selectionRows();
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Coverage settings", JOptionPane.WARNING_MESSAGE);
            }
        }
        super.dispose();
    }

    static Dimension boundedSize(Dimension requested, Dimension usable) {
        return new Dimension(Math.min(requested.width, Math.max(1, usable.width - 24)),
                Math.min(requested.height, Math.max(1, usable.height - 24)));
    }

    private static void fitToScreen(JDialog dialog, Dimension minimum) {
        // GraphicsConfiguration bounds and toolkit insets are both in Swing's logical pixels.
        var screen = dialog.getOwner().getGraphicsConfiguration();
        var area = screen.getBounds();
        var insets = dialog.getToolkit().getScreenInsets(screen);
        area.setBounds(area.x + insets.left, area.y + insets.top,
                area.width - insets.left - insets.right, area.height - insets.top - insets.bottom);
        dialog.setMinimumSize(boundedSize(minimum, area.getSize()));
        dialog.pack();
        dialog.setSize(boundedSize(dialog.getSize(), area.getSize()));
        dialog.setLocation(area.x + (area.width - dialog.getWidth()) / 2,
                area.y + (area.height - dialog.getHeight()) / 2);
    }

    private DatasetCoverage.Selection showSelection(JLabel label) {
        var selection = coverage.selections().get(selector.getSelectedIndex());
        String description = selection.scenarios() + (selection.scenarios() == 1 ? " scenario" : " scenarios")
                + " · " + selection.countedAgainst();
        label.setText(description);
        label.setToolTipText(description);
        return selection;
    }

    static void open(JFrame parent, List<String[]> scenarioRows) {
        BackgroundTaskRunner.run(
                parent,
                "Estimate Coverage",
                "Loading ODD parameters and generated scenarios...",
                () -> DatasetCoverage.load(StructuralCoverageSupport.loadCoverageContext(scenarioRows)),
                coverage -> {
                    if (coverage.selections().get(0).scenarios() == 0) {
                        JOptionPane.showMessageDialog(
                                parent,
                                "No generated scenarios were found. Generate or save scenarios first.",
                                "Estimate Coverage",
                                JOptionPane.INFORMATION_MESSAGE
                        );
                        return;
                    }
                    if (coverage.error() != null) {
                        JOptionPane.showMessageDialog(parent, coverage.error(), "Dataset Report", JOptionPane.ERROR_MESSAGE);
                    }
                    new StructuralCoverageDialog(parent, coverage).setVisible(true);
                },
                error -> JOptionPane.showMessageDialog(
                        parent,
                        "Unable to prepare coverage estimate: " + error.getMessage(),
                        "Estimate Coverage",
                        JOptionPane.ERROR_MESSAGE
                )
        );
    }

    /** Current bin settings of the Coverage Estimate table; the coverage map uses the same bins. */
    List<StructuralCoverageSupport.ParameterSelectionRow> selectionRows() {
        if (parameterTable.isEditing() && !parameterTable.getCellEditor().stopCellEditing()) {
            throw new IllegalArgumentException("Finish editing the bin settings before calculating coverage.");
        }
        List<StructuralCoverageSupport.ParameterSelectionRow> rows = new ArrayList<>();
        for (int row = 0; row < context.parameterDefinitions().size(); row++) {
            StructuralCoverageSupport.ParameterDefinition definition = context.parameterDefinitions().get(row);
            rows.add(new StructuralCoverageSupport.ParameterSelectionRow(
                    definition.id(),
                    definition.pathDisplay(),
                    definition.variableName(),
                    definition.type(),
                    definition.min(),
                    definition.max(),
                    valueAt(row, 5),
                    valueAt(row, 6)
            ));
        }
        try {
            bucketWidths.save(rows);
        } catch (java.io.IOException ex) {
            JOptionPane.showMessageDialog(this, "Could not save bucket widths: " + ex.getMessage(),
                    "Coverage settings", JOptionPane.WARNING_MESSAGE);
        }
        return rows;
    }

    private void calculateCoverage() {
        try {
            List<StructuralCoverageSupport.ParameterSelectionRow> rows = selectionRows();
            int buckets = pairwise.bucketCount();
            int selected = selector.getSelectedIndex();

            BackgroundTaskRunner.run(
                    this,
                    "Estimate Coverage",
                    "Calculating pruning, parameter and pairwise coverage...",
                    () -> coverage.calculate(rows, buckets),
                    estimates -> {
                        pairwise.display(estimates.get(selected).pairs());
                        CoverageReportDialog reportDialog = new CoverageReportDialog(this, estimates, selected);
                        reportDialog.setVisible(true);
                    },
                    error -> JOptionPane.showMessageDialog(
                            this,
                            "Unable to calculate coverage estimate: " + error.getMessage(),
                            "Estimate Coverage",
                            JOptionPane.ERROR_MESSAGE
                    )
            );
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Invalid Coverage Estimate Configuration", JOptionPane.WARNING_MESSAGE);
        }
    }

    private String valueAt(int row, int column) {
        Object value = parameterModel.getValueAt(row, column);
        return value == null ? "" : String.valueOf(value);
    }

    private static String formatNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < 1e-9) {
            return String.format(Locale.US, "%.0f", value);
        }
        return String.format(Locale.US, "%.4f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    static String pairwiseNote(PairwiseView view) {
        var pairs = view.counted();
        return "Pairwise coverage excludes " + pairs.unreachable()
                + " unreachable cells and " + pairs.outside() + " scenarios outside the ODD"
                + PairwiseCoveragePanel.unreadableNotice(pairs) + ".";
    }

    private static final class CoverageReportDialog extends JDialog {

        private static final Color PAGE_BACKGROUND = new Color(0xF6F8FB);
        private static final Color CARD_BACKGROUND = Color.WHITE;
        private static final Color BORDER_COLOR = new Color(0xD9E2EC);
        private static final Color TEXT_PRIMARY = new Color(0x1F2933);
        private static final Color TEXT_SECONDARY = new Color(0x52606D);
        private static final Color OVERALL_COLOR = new Color(0x0A7D5A);
        private static final Color PRUNING_COLOR = new Color(0x1769AA);
        private static final Color PARAMETER_COLOR = new Color(0xE67E22);

        private final PairwiseView pairwise;
        private final PairwiseCoverage.Result pairs;

        private CoverageReportDialog(JDialog parent, List<DatasetCoverage.Estimate> estimates, int selected) {
            super(parent, "Estimate Coverage Report", true);
            var estimate = estimates.get(selected);
            var report = estimate.report();
            pairwise = estimate.pairs();
            pairs = pairwise.counted();
            setLayout(new BorderLayout(10, 10));

            JPanel header = new JPanel();
            header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
            header.setBackground(PAGE_BACKGROUND);
            header.setBorder(BorderFactory.createEmptyBorder(12, 12, 0, 12));

            JLabel title = new JLabel("Coverage Report");
            title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
            title.setForeground(TEXT_PRIMARY);

            JLabel subtitle = new JLabel(
                    "Project: " + report.projectName() + "    Data set: " + estimate.selection().name()
                            + "    Scenarios analyzed: " + report.scenarioCount(),
                    SwingConstants.LEFT
            );
            subtitle.setForeground(TEXT_SECONDARY);

            header.add(title);
            header.add(Box.createVerticalStrut(4));
            header.add(subtitle);
            add(header, BorderLayout.NORTH);

            JTabbedPane tabs = new JTabbedPane();
            tabs.addTab("Report", wrapPanel(buildSummaryReport(report)));
            tabs.addTab("Summary", wrapTable(buildSummaryTable(report)));
            tabs.addTab("Structural Details", wrapTable(buildStructuralTable(report)));
            tabs.addTab("Parameter Details", wrapTable(buildParameterTable(report)));
            tabs.addTab("Pairwise Details", PairwiseCoveragePanel.details(pairwise));
            if (estimates.size() > 1) {
                var table = new JTable(DatasetCoverage.table(estimates)) {
                    @Override public String getToolTipText(java.awt.event.MouseEvent e) {
                        int row = rowAtPoint(e.getPoint());
                        int col = columnAtPoint(e.getPoint());
                        return row < 0 || col < 0 ? null : getValueAt(row, col).toString();
                    }
                };
                int[] widths = {110, 75, 235, 80, 90, 120, 130, 125, 95};
                for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
                table.setRowSelectionInterval(selected, selected);
                tabs.addTab("Data Sets", wrapTable(table));
            }
            add(tabs, BorderLayout.CENTER);

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            buttons.setBackground(PAGE_BACKGROUND);
            JButton closeButton = new JButton("Close");
            closeButton.addActionListener(e -> dispose());
            buttons.add(closeButton);
            add(buttons, BorderLayout.SOUTH);

            getContentPane().setBackground(PAGE_BACKGROUND);
            fitToScreen(this, new Dimension(1050, 640));
        }

        private JScrollPane wrapTable(JTable table) {
            JScrollPane scrollPane = new JScrollPane(table);
            scrollPane.setPreferredSize(new Dimension(980, 500));
            return scrollPane;
        }

        private JScrollPane wrapPanel(JPanel panel) {
            JScrollPane scrollPane = new JScrollPane(panel);
            scrollPane.setPreferredSize(new Dimension(980, 500));
            scrollPane.setBorder(BorderFactory.createEmptyBorder());
            scrollPane.getVerticalScrollBar().setUnitIncrement(16);
            return scrollPane;
        }

        private JPanel buildSummaryReport(StructuralCoverageSupport.CoverageReport report) {
            JPanel container = new JPanel();
            container.setLayout(new BoxLayout(container, BoxLayout.Y_AXIS));
            container.setBackground(PAGE_BACKGROUND);
            container.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

            container.add(buildHeroCard(report));
            container.add(Box.createVerticalStrut(12));

            JPanel metricGrid = new JPanel(new GridLayout(1, 4, 10, 0));
            metricGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
            metricGrid.setOpaque(false);
            metricGrid.add(buildMetricCard(
                    "Overall Coverage",
                    "Mean of pruning and parameter coverage",
                    null,
                    report.overallCoveragePercent(),
                    OVERALL_COLOR
            ));
            metricGrid.add(buildMetricCard(
                    "Pruning Coverage",
                    "Coverage of specialization choices from pruning",
                    report.coveredStructuralOptions(),
                    report.totalStructuralOptions(),
                    report.structuralCoveragePercent(),
                    PRUNING_COLOR
            ));
            metricGrid.add(buildMetricCard(
                    "Parameter Coverage",
                    "Coverage of configured ODD value bins",
                    report.coveredParameterBins(),
                    report.totalParameterBins(),
                    report.parameterCoveragePercent(),
                    PARAMETER_COLOR
            ));
            metricGrid.add(buildMetricCard(
                    "Pairwise Coverage",
                    "Covered / reachable cells (" + pairs.gaps() + " gaps)",
                    pairs.covered(), pairs.reachable(), pairs.percent(), new Color(0x6554B5)
            ));
            container.add(metricGrid);
            container.add(Box.createVerticalStrut(12));

            JPanel insightPanel = createCardPanel();
            insightPanel.setLayout(new BoxLayout(insightPanel, BoxLayout.Y_AXIS));
            insightPanel.add(sectionTitle("Coverage Notes"));
            insightPanel.add(Box.createVerticalStrut(8));
            insightPanel.add(noteLabel(buildInsightText(report)));
            insightPanel.add(Box.createVerticalStrut(10));
            insightPanel.add(noteLabel("Pruning uncovered: "
                    + report.uncoveredStructuralOptions()
                    + " of " + report.totalStructuralOptions()
                    + " options"));
            insightPanel.add(Box.createVerticalStrut(4));
            insightPanel.add(noteLabel("Parameter bins uncovered: "
                    + report.uncoveredParameterBins()
                    + " of " + report.totalParameterBins()
                    + " bins"));
            insightPanel.add(Box.createVerticalStrut(4));
            insightPanel.add(noteLabel(pairwiseNote(pairwise)));
            if (!pairwise.allPairsNote().isEmpty()) {
                insightPanel.add(Box.createVerticalStrut(4));
                insightPanel.add(noteLabel(pairwise.allPairsNote()));
            }
            container.add(insightPanel);

            return container;
        }

        private JPanel buildHeroCard(StructuralCoverageSupport.CoverageReport report) {
            JPanel card = createCardPanel();
            card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

            JLabel label = new JLabel("Overall Coverage Status");
            label.setForeground(TEXT_SECONDARY);
            label.setAlignmentX(Component.LEFT_ALIGNMENT);

            JLabel percent = new JLabel(formatPercent(report.overallCoveragePercent()));
            percent.setForeground(OVERALL_COLOR);
            percent.setFont(percent.getFont().deriveFont(Font.BOLD, 28f));
            percent.setAlignmentX(Component.LEFT_ALIGNMENT);

            JLabel details = new JLabel(overallCoverageDetails(report));
            details.setForeground(TEXT_PRIMARY);
            details.setAlignmentX(Component.LEFT_ALIGNMENT);

            JProgressBar progressBar = createProgressBar(report.overallCoveragePercent(), OVERALL_COLOR);
            progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);

            card.add(label);
            card.add(Box.createVerticalStrut(8));
            card.add(percent);
            card.add(Box.createVerticalStrut(4));
            card.add(details);
            card.add(Box.createVerticalStrut(12));
            card.add(progressBar);

            return card;
        }

        private JPanel buildMetricCard(String title,
                                       String subtitle,
                                       int covered,
                                       int total,
                                       double percentage,
                                       Color accentColor) {
            return buildMetricCard(title, subtitle, covered + " / " + total, percentage, accentColor);
        }

        private JPanel buildMetricCard(String title,
                                       String subtitle,
                                       String ratio,
                                       double percentage,
                                       Color accentColor) {
            JPanel card = createCardPanel();
            card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

            JLabel titleLabel = new JLabel(title);
            titleLabel.setForeground(TEXT_PRIMARY);
            titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 14f));
            titleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

            JLabel subtitleLabel = new JLabel("<html><body style='width:145px'>" + subtitle + "</body></html>");
            subtitleLabel.setForeground(TEXT_SECONDARY);
            subtitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

            String formattedPercentage = formatPercent(percentage);
            JLabel valueLabel = new JLabel(ratio == null ? formattedPercentage : ratio);
            valueLabel.setForeground(accentColor);
            valueLabel.setFont(valueLabel.getFont().deriveFont(Font.BOLD, 22f));
            valueLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

            JProgressBar progressBar = createProgressBar(percentage, accentColor);
            progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);

            card.add(titleLabel);
            card.add(Box.createVerticalStrut(6));
            card.add(subtitleLabel);
            card.add(Box.createVerticalStrut(12));
            card.add(valueLabel);
            if (ratio != null) {
                JLabel percentLabel = new JLabel(formattedPercentage);
                percentLabel.setForeground(TEXT_PRIMARY);
                percentLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
                card.add(Box.createVerticalStrut(4));
                card.add(percentLabel);
            }
            card.add(Box.createVerticalStrut(10));
            card.add(progressBar);

            return card;
        }

        private JProgressBar createProgressBar(double percentage, Color accentColor) {
            JProgressBar progressBar = new JProgressBar(0, 1000);
            progressBar.setValue((int) Math.round(Math.max(0.0, Math.min(100.0, percentage)) * 10));
            progressBar.setStringPainted(true);
            progressBar.setString(formatPercent(percentage));
            progressBar.setForeground(accentColor);
            progressBar.setBackground(new Color(0xE9EEF5));
            progressBar.setBorder(BorderFactory.createEmptyBorder());
            progressBar.setPreferredSize(new Dimension(165, 22));
            progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
            return progressBar;
        }

        private JPanel createCardPanel() {
            JPanel panel = new JPanel();
            panel.setBackground(CARD_BACKGROUND);
            Border border = BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(BORDER_COLOR, 1, true),
                    BorderFactory.createEmptyBorder(14, 14, 14, 14)
            );
            panel.setBorder(border);
            panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            return panel;
        }

        private JLabel sectionTitle(String text) {
            JLabel label = new JLabel(text);
            label.setForeground(TEXT_PRIMARY);
            label.setFont(label.getFont().deriveFont(Font.BOLD, 15f));
            label.setAlignmentX(Component.LEFT_ALIGNMENT);
            return label;
        }

        private JLabel noteLabel(String text) {
            JLabel label = new JLabel("<html><body style='width:660px'>" + text + "</body></html>");
            label.setForeground(TEXT_SECONDARY);
            label.setAlignmentX(Component.LEFT_ALIGNMENT);
            return label;
        }

        private String overallCoverageDetails(StructuralCoverageSupport.CoverageReport report) {
            boolean hasPruning = report.totalStructuralOptions() > 0;
            boolean hasParameters = report.totalParameterBins() > 0;
            if (hasPruning && hasParameters) {
                return "Mean of pruning coverage (" + formatPercent(report.structuralCoveragePercent())
                        + ") and parameter coverage (" + formatPercent(report.parameterCoveragePercent()) + ")";
            }
            if (hasPruning) {
                return "Pruning coverage only. The model has no parameter bins.";
            }
            if (hasParameters) {
                return "Parameter coverage only. The model has no pruning choices.";
            }
            return "The model has no pruning choices or parameter bins.";
        }

        private String buildInsightText(StructuralCoverageSupport.CoverageReport report) {
            if (report.overallCoveragePercent() >= 90.0) {
                return "Overall coverage is strong. Focus next on any remaining uncovered pruning choices or parameter bins, and check edge-case scenario quality.";
            }
            if (report.overallCoveragePercent() >= 60.0) {
                return "Coverage is moderate. The generated set explores a useful part of the design space, but there are still meaningful gaps in pruning choices and/or ODD bins.";
            }
            return "Coverage is still low relative to the reachable design space. Generate additional scenarios or adjust bin definitions to improve structural and parameter exploration.";
        }

        private JTable buildSummaryTable(StructuralCoverageSupport.CoverageReport report) {
            DefaultTableModel model = new DefaultTableModel(
                    new Object[]{"Metric", "Covered", "Gaps", "Total / Reachable", "Coverage"}, 0);
            model.addRow(new Object[]{
                    "Pruning Coverage",
                    report.coveredStructuralOptions(),
                    report.uncoveredStructuralOptions(),
                    report.totalStructuralOptions(),
                    formatPercent(report.structuralCoveragePercent())
            });
            model.addRow(new Object[]{
                    "Parameter Coverage",
                    report.coveredParameterBins(),
                    report.uncoveredParameterBins(),
                    report.totalParameterBins(),
                    formatPercent(report.parameterCoveragePercent())
            });
            model.addRow(new Object[]{
                    "Pairwise Coverage", pairs.covered(), pairs.gaps(), pairs.reachable(), formatPercent(pairs.percent())
            });
            model.addRow(new Object[]{
                    "Overall Coverage",
                    "-",
                    "-",
                    "-",
                    formatPercent(report.overallCoveragePercent())
            });
            JTable table = new JTable(model);
            table.setDefaultEditor(Object.class, null);
            table.setRowSelectionAllowed(false);
            table.setAutoCreateRowSorter(false);
            return table;
        }

        private JTable buildStructuralTable(StructuralCoverageSupport.CoverageReport report) {
            DefaultTableModel model = new DefaultTableModel(
                    new Object[]{"Decision Node", "Option", "Domain Path", "Covered"}, 0);
            for (StructuralCoverageSupport.StructuralCoverageResult result : report.structuralResults()) {
                model.addRow(new Object[]{
                        result.decisionNode(),
                        result.optionLabel(),
                        result.pathDisplay(),
                        result.covered() ? "Yes" : "No"
                });
            }
            JTable table = new JTable(model);
            table.setDefaultEditor(Object.class, null);
            table.setAutoCreateRowSorter(true);
            return table;
        }

        private JTable buildParameterTable(StructuralCoverageSupport.CoverageReport report) {
            DefaultTableModel model = new DefaultTableModel(
                    new Object[]{"ODD Path", "Variable", "Type", "Range", "Covered", "Total Bins", "Coverage", "Uncovered Bins"}, 0);
            for (StructuralCoverageSupport.ParameterCoverageResult result : report.parameterResults()) {
                model.addRow(new Object[]{
                        result.pathDisplay(),
                        result.variableName(),
                        result.type(),
                        "[" + formatNumber(result.min()) + " - " + formatNumber(result.max()) + "]",
                        result.coveredBins(),
                        result.totalBins(),
                        formatPercent(result.coveragePercent()),
                        result.uncoveredBinLabels()
                });
            }
            JTable table = new JTable(model);
            table.setDefaultEditor(Object.class, null);
            table.setAutoCreateRowSorter(true);
            return table;
        }

        private String formatPercent(double value) {
            return PairwiseCoveragePanel.percent(value);
        }
    }
}
