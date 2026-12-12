package odme.odmeeditor;

import odme.sampling.SamplingOptions;
import odme.sampling.SamplingOptionsPanel;

import static odme.jtreetograph.JtreeToGraphVariables.nodeNumber;
import static odme.jtreetograph.JtreeToGraphVariables.undoManager;
import static odme.odmeeditor.XmlUtils.sesview;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.*;
import javax.swing.border.EtchedBorder;
import javax.swing.event.ChangeListener;
import javax.swing.table.DefaultTableModel;

import odme.behaviour.Behaviour;
import odme.core.EditorContext;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;

import com.google.common.collect.ArrayListMultimap;
import com.mxgraph.util.mxUndoManager;

import odme.jtreetograph.JtreeToGraphGeneral;


public class ScenarioList extends JPanel {

	private static final long serialVersionUID = 1L;
    private static ScenarioList activeScenarioList;
	private JTable table;
	private DefaultTableModel model;
    private JFrame frame;
    private SwingWorker<Void, Void> artifactSyncWorker;

    public void createScenarioListWindow() {
        if (activeScenarioList != null
                && activeScenarioList.frame != null
                && activeScenarioList.frame.isDisplayable()) {
            activeScenarioList.reloadTableData(false);
            activeScenarioList.focusScenarioListWindow();
            return;
        }

		JToolBar toolBar = new JToolBar();
		toolBar.setFloatable(false);

		JButton automaticScenarioGenerationBtn = new JButton("Automatic Scenario Generation");
		automaticScenarioGenerationBtn.addActionListener(new ActionListener() {
			@Override
			public void actionPerformed(ActionEvent e) {
				performAutomaticScenarioGeneration();
			}
		});

		JButton cartesianScenarioGenerationBtn = new JButton("Cartesian Scenario Generation");
		cartesianScenarioGenerationBtn.addActionListener(new ActionListener() {
			@Override
			public void actionPerformed(ActionEvent e) {
				performCartesianScenarioGeneration();
			}
		});

		JButton structuralCoverageBtn = new JButton("Estimate Coverage");
		structuralCoverageBtn.addActionListener(new ActionListener() {
			@Override
			public void actionPerformed(ActionEvent e) {
				performStructuralCoverage();
			}
		});

		JButton deleteSelectedBtn = new JButton("Delete Selected");
		deleteSelectedBtn.addActionListener(new ActionListener() {
			@Override
			public void actionPerformed(ActionEvent e) {
				deleteSelectedScenarios();
			}
		});

		JButton deleteGeneratedBtn = new JButton("Delete Generated");
		deleteGeneratedBtn.addActionListener(new ActionListener() {
			@Override
			public void actionPerformed(ActionEvent e) {
				deleteGeneratedScenarios();
			}
		});

		JButton refreshBtn = new JButton("Refresh Scenario List");
		refreshBtn.addActionListener(new ActionListener() {
			@Override
			public void actionPerformed(ActionEvent e) {
				reloadTableData(true);
			}
		});

		toolBar.add(automaticScenarioGenerationBtn);
		toolBar.addSeparator();
		toolBar.add(cartesianScenarioGenerationBtn);
		toolBar.addSeparator();
		toolBar.add(deleteSelectedBtn);
		toolBar.addSeparator();
		toolBar.add(deleteGeneratedBtn);
		toolBar.addSeparator();
		toolBar.add(refreshBtn);
		toolBar.addSeparator();
		toolBar.add(structuralCoverageBtn);
    	
    	model = new DefaultTableModel(new String[]{"Name", "Risk", "Remarks"}, 0);

        table = new JTable(model);
        table.setShowVerticalLines(true);
        table.setDefaultEditor(Object.class, null);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        
        table.setAutoCreateRowSorter(true);
        reloadTableData(false);
        
        final JPopupMenu popupMenu = new JPopupMenu();
        JMenuItem openItem = new JMenuItem("Open");
        JMenuItem deleteSelectedItem = new JMenuItem("Delete Selected");
        JMenuItem deleteGeneratedItem = new JMenuItem("Delete Generated");
        JMenuItem refreshItem = new JMenuItem("Refresh");
        
        openItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
            	openSelectedScenario();
            }
        });
        
        popupMenu.add(openItem);
        popupMenu.add(deleteSelectedItem);
        popupMenu.add(deleteGeneratedItem);
        popupMenu.add(refreshItem);
        
        deleteSelectedItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
            	deleteSelectedScenarios();
            }
        });

        deleteGeneratedItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                deleteGeneratedScenarios();
            }
        });

        refreshItem.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                reloadTableData(true);
            }
        });
         
        table.setComponentPopupMenu(popupMenu);
        
        table.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int row = getSelectedModelRow();
                    if (row < 0) {
                    	return;
                    }

                    String name = (String) model.getValueAt(row, 0);
                    String risk = (String) model.getValueAt(row, 1);
                    String remarks = (String) model.getValueAt(row, 2);
 
                    updateTableData(name, risk, remarks);
                }
            }
        });
        
        
//        TableRowSorter<TableModel> sorter = new TableRowSorter<TableModel>(table.getModel());
//        table.setRowSorter(sorter);
//
//        List<RowSorter.SortKey> sortKeys = new ArrayList<>(25);
//        sortKeys.add(new RowSorter.SortKey(3, SortOrder.ASCENDING));
//        sortKeys.add(new RowSorter.SortKey(0, SortOrder.ASCENDING));
//        sorter.setSortKeys(sortKeys);
                
        frame = new JFrame("Scenario List");
        activeScenarioList = this;
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (activeScenarioList == ScenarioList.this) {
                    activeScenarioList = null;
                }
            }
        });
        JPanel panelCenter = new JPanel();
                
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(480, 200));
                
        panelCenter.add(scroll);
                
        panelCenter.setBorder(new EtchedBorder());

		frame.add(toolBar, BorderLayout.NORTH);

        int width = 1080;
        int height = 280;
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        int x = (screen.width - width) / 2;
        int y = (screen.height - height) / 2;

        frame.pack();
                
        frame.setBounds(x, y, width, height);
        frame.setSize(width, height);
                
        frame.add(panelCenter, BorderLayout.CENTER);

        frame.setResizable(false);
        frame.setVisible(true);
        focusScenarioListWindow();
    }

    private void performAutomaticScenarioGeneration() {
        AutomaticScenarioGeneration.GenerationPreview preview;
        try {
            preview = AutomaticScenarioGeneration.inspectProject();
        }
        catch (Exception ex) {
            JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                    "Unable to inspect the current domain model.\n" + ex.getMessage(),
                    "Automatic Scenario Generation",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (preview.multiAspectCount() > 0) {
            JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                    "Automatic Scenario Generation currently supports specialization pruning only.\n"
                            + "Detected " + preview.multiAspectCount() + " multi-aspect node(s) in the domain model.",
                    "Automatic Scenario Generation",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        AutomaticGenerationOptions options = showAutomaticScenarioGenerationDialog(preview);
        if (options == null) {
            return;
        }

        BackgroundTaskRunner.run(
                this,
                "Automatic Scenario Generation",
                "Generating pruned scenario models with constrained Latin Hypercube sampling...",
                () -> AutomaticScenarioGeneration.generateAll(
                        options.prefix(), options.samplesPerCombination(), options.seed(), options.sampling()),
                result -> {
                    if (result.createdCount() > 0) {
                        reloadTableData();
                    }
                    focusScenarioListWindow();
                    JOptionPane.showMessageDialog(
                            frame != null ? frame : Main.frame,
                            scrollableSummary(buildSuccessMessage(result)),
                            "Automatic Scenario Generation",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                }
        );
    }

    private void performCartesianScenarioGeneration() {
        AutomaticScenarioGeneration.GenerationPreview preview;
        try {
            preview = AutomaticScenarioGeneration.inspectProject();
        }
        catch (Exception ex) {
            JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                    "Unable to inspect the current domain model.\n" + ex.getMessage(),
                    "Cartesian Scenario Generation",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        if (preview.multiAspectCount() > 0) {
            JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                    "Cartesian Scenario Generation currently supports specialization pruning only.\n"
                            + "Detected " + preview.multiAspectCount() + " multi-aspect node(s) in the domain model.",
                    "Cartesian Scenario Generation",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        CartesianGenerationOptions options = showCartesianScenarioGenerationDialog(preview);
        if (options == null) {
            return;
        }

        BackgroundTaskRunner.run(
                this,
                "Cartesian Scenario Generation",
                "Generating pruned scenario models with Cartesian variable combinations...",
                () -> AutomaticScenarioGeneration.generateCartesian(options.prefix(), options.levelsPerVariable()),
                result -> {
                    reloadTableData();
                    focusScenarioListWindow();
                    JOptionPane.showMessageDialog(
                            frame != null ? frame : Main.frame,
                            buildSuccessMessage(
                                    result,
                                    "using Cartesian variable combinations",
                                    "Levels per sampled variable"
                            ),
                            "Cartesian Scenario Generation",
                            JOptionPane.INFORMATION_MESSAGE
                    );
                }
        );
    }

    private AutomaticGenerationOptions showAutomaticScenarioGenerationDialog(
            AutomaticScenarioGeneration.GenerationPreview preview) {
        JTextField prefixField = new JTextField("AutoScenario");
        JTextField seedField = new JTextField();
        JSpinner samplesSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 1000, 1));
        JLabel totalLabel = new JLabel();
        JLabel limitLabel = new JLabel(" ");

        Runnable refreshSummary = () -> {
            int samples = ((Number) samplesSpinner.getValue()).intValue();
            totalLabel.setText("Requested scenario models: " + preview.projectedScenarioModels(samples));
            if (preview.exceedsScenarioLimit(samples)) {
                limitLabel.setText("This exceeds the current limit of "
                        + AutomaticScenarioGeneration.maxGeneratedScenarioModels() + " scenario models.");
            }
            else {
                limitLabel.setText(" ");
            }
        };
        ChangeListener changeListener = e -> refreshSummary.run();
        samplesSpinner.addChangeListener(changeListener);
        refreshSummary.run();

        JPanel summaryPanel = new JPanel(new GridLayout(0, 1, 0, 4));
        summaryPanel.add(new JLabel("Project: " + preview.projectName()));
        summaryPanel.add(new JLabel("Structural combinations after pruning: " + preview.totalCombinations()));
        summaryPanel.add(new JLabel("Specialization nodes: " + preview.specializations().size()));
        summaryPanel.add(totalLabel);
        summaryPanel.add(limitLabel);

        JPanel inputPanel = new JPanel(new GridLayout(0, 1, 0, 4));
        inputPanel.add(new JLabel("Scenario name prefix"));
        inputPanel.add(prefixField);
        inputPanel.add(new JLabel("Variable samples per pruned combination"));
        inputPanel.add(samplesSpinner);
        inputPanel.add(new JLabel("Seed (optional)"));
        inputPanel.add(seedField);
        SamplingOptionsPanel advanced = new SamplingOptionsPanel();

        JPanel container = new JPanel(new BorderLayout(0, 12));
        container.add(summaryPanel, BorderLayout.NORTH);
        container.add(inputPanel, BorderLayout.CENTER);
        container.add(advanced, BorderLayout.SOUTH);

        while (true) {
            int option = JOptionPane.showConfirmDialog(
                    frame != null ? frame : Main.frame,
                    container,
                    "Automatic Scenario Generation",
                    JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE
            );
            if (option != JOptionPane.OK_OPTION) {
                return null;
            }

            int samples = ((Number) samplesSpinner.getValue()).intValue();
            if (!preview.exceedsScenarioLimit(samples)) {
                try {
                    Long seed = seedField.getText().isBlank() ? null : Long.valueOf(seedField.getText().trim());
                    return new AutomaticGenerationOptions(prefixField.getText(), samples, seed, advanced.options());
                } catch (java.text.ParseException error) {
                    JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                            "Enter whole numbers: attempt factor ≥ 1 and both repair limits ≥ 0.", "Invalid Sampling Settings",
                            JOptionPane.ERROR_MESSAGE);
                    continue;
                } catch (NumberFormatException error) {
                    JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                            "Seed must be a whole number in the signed 64-bit range.", "Invalid Seed",
                            JOptionPane.ERROR_MESSAGE);
                    continue;
                }
            }

            JOptionPane.showMessageDialog(
                    frame != null ? frame : Main.frame,
                    "Requested generation exceeds the current limit of "
                            + AutomaticScenarioGeneration.maxGeneratedScenarioModels()
                            + " scenario models.\nReduce the samples per combination and try again.",
                    "Automatic Scenario Generation",
                    JOptionPane.WARNING_MESSAGE
            );
        }
    }

    private JScrollPane scrollableSummary(String message) {
        JTextArea text = new JTextArea(message, (int) message.lines().limit(20).count(), 64);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setCaretPosition(0);
        return new JScrollPane(text);
    }

    private String buildSuccessMessage(AutomaticScenarioGeneration.GenerationResult result) {
        return buildSuccessMessage(result, "", "Variable samples per combination");
    }

    private String buildSuccessMessage(AutomaticScenarioGeneration.GenerationResult result,
                                       String modeDescription,
                                       String settingLabel) {
        StringBuilder message = new StringBuilder();
        if (result.options() != null && result.createdCount() == 0) {
            message.append("No scenarios were created for ").append(result.projectName());
        } else {
            message.append("Created ").append(result.createdCount())
                    .append(" scenario model(s) for ").append(result.projectName());
        }
        if (modeDescription != null && !modeDescription.isBlank()) {
            message.append(' ').append(modeDescription);
        }
        message.append('.');
        message.append('\n').append('\n')
                .append("Structural combinations: ").append(result.structuralCombinationCount()).append('\n')
                .append(settingLabel).append(": ").append(result.samplesPerCombination());
        if (result.seed() != null) {
            message.append('\n').append("Seed: ").append(result.seed());
        }

        if (result.options() != null) {
            message.append("\nFallback: ").append(result.options().fallback().displayName());
            message.append("\nAccepted ").append(result.acceptedSamples()).append(" of ")
                    .append(result.requestedSamples()).append(" requested samples");
            if (result.samplingReport() != null) {
                message.append('\n').append(result.samplingReport().repairSummary());
            }
            int count = result.shortfalls().size();
            if (count > 0) {
                message.append("\n\n").append(count).append(" combination(s) got fewer samples than requested");
                result.shortfalls().stream().limit(10).forEach(shortfall -> message.append('\n')
                        .append(shortfall.combination()).append(" — ").append(shortfall.accepted())
                        .append('/').append(shortfall.requested()));
                if (count > 10) {
                    message.append("\n…and ").append(count - 10).append(" more");
                }
            }
        }

        if (!result.droppedConstraints().isEmpty()) {
            long constraints = result.droppedConstraints().stream()
                    .map(AutomaticScenarioGeneration.DroppedConstraint::constraint).distinct().count();
            long combinations = result.droppedConstraints().stream()
                    .map(AutomaticScenarioGeneration.DroppedConstraint::combination).distinct().count();
            message.append("\n\n").append(constraints).append(" constraint(s) skipped in ")
                    .append(combinations).append(" combination(s) because they refer to variables pruned there:\n");
            List<String> details = result.droppedConstraints().stream()
                    .map(report -> report.constraint() + " — missing " + report.missingReferences().stream()
                            .map(reference -> "@" + reference).collect(java.util.stream.Collectors.joining(", ")))
                    .distinct().toList();
            details.stream().limit(10).forEach(detail -> message.append(detail).append('\n'));
            if (details.size() > 10) {
                message.append("…and ").append(details.size() - 10).append(" more\n");
            }
        }

        if (!result.createdScenarioNames().isEmpty()) {
            message.append('\n').append('\n').append("First generated scenarios:\n");
            int previewCount = Math.min(result.createdScenarioNames().size(), 10);
            for (int i = 0; i < previewCount; i++) {
                message.append("- ").append(result.createdScenarioNames().get(i)).append('\n');
            }
            if (result.createdScenarioNames().size() > previewCount) {
                message.append("- ...");
            }
        }

        return message.toString();
    }

    private record AutomaticGenerationOptions(String prefix, int samplesPerCombination, Long seed, SamplingOptions sampling) {
    }

    private CartesianGenerationOptions showCartesianScenarioGenerationDialog(
            AutomaticScenarioGeneration.GenerationPreview preview) {
        JTextField prefixField = new JTextField("CartesianScenario");
        JSpinner levelsSpinner = new JSpinner(new SpinnerNumberModel(2, 1, 1000, 1));
        JLabel totalLabel = new JLabel();
        JLabel variableLabel = new JLabel();
        JLabel limitLabel = new JLabel(" ");

        Runnable refreshSummary = () -> {
            int levels = ((Number) levelsSpinner.getValue()).intValue();
            try {
                AutomaticScenarioGeneration.CartesianGenerationPreview cartesianPreview =
                        AutomaticScenarioGeneration.inspectCartesianProject(levels);
                totalLabel.setText("Projected scenario models to create: "
                        + cartesianPreview.projectedScenarioModels());
                variableLabel.setText("Variables expanded per pruned structure: "
                        + formatExpandedVariableRange(cartesianPreview.minExpandedVariableCount(),
                        cartesianPreview.maxExpandedVariableCount()));
                if (cartesianPreview.exceedsScenarioLimit()) {
                    limitLabel.setText("This exceeds the current limit of "
                            + AutomaticScenarioGeneration.maxGeneratedScenarioModels() + " scenario models.");
                }
                else {
                    limitLabel.setText(" ");
                }
            }
            catch (Exception ex) {
                totalLabel.setText("Projected scenario models to create: unavailable");
                variableLabel.setText("Variables expanded per pruned structure: unavailable");
                limitLabel.setText("Inspection will be validated when you click OK.");
            }
        };
        ChangeListener changeListener = e -> refreshSummary.run();
        levelsSpinner.addChangeListener(changeListener);
        refreshSummary.run();

        JPanel summaryPanel = new JPanel(new GridLayout(0, 1, 0, 4));
        summaryPanel.add(new JLabel("Project: " + preview.projectName()));
        summaryPanel.add(new JLabel("Structural combinations after pruning: " + preview.totalCombinations()));
        summaryPanel.add(new JLabel("Specialization nodes: " + preview.specializations().size()));
        summaryPanel.add(totalLabel);
        summaryPanel.add(variableLabel);
        summaryPanel.add(limitLabel);

        JPanel inputPanel = new JPanel(new GridLayout(0, 1, 0, 4));
        inputPanel.add(new JLabel("Scenario name prefix"));
        inputPanel.add(prefixField);
        inputPanel.add(new JLabel("Levels per sampled variable"));
        inputPanel.add(levelsSpinner);
        inputPanel.add(new JLabel("Numeric variables use evenly spaced min/max levels. "
                + "Boolean variables expand to true/false when levels > 1."));

        JPanel container = new JPanel(new BorderLayout(0, 12));
        container.add(summaryPanel, BorderLayout.NORTH);
        container.add(inputPanel, BorderLayout.CENTER);

        while (true) {
            int option = JOptionPane.showConfirmDialog(
                    frame != null ? frame : Main.frame,
                    container,
                    "Cartesian Scenario Generation",
                    JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE
            );
            if (option != JOptionPane.OK_OPTION) {
                return null;
            }

            int levels = ((Number) levelsSpinner.getValue()).intValue();
            AutomaticScenarioGeneration.CartesianGenerationPreview cartesianPreview;
            try {
                cartesianPreview = AutomaticScenarioGeneration.inspectCartesianProject(levels);
            }
            catch (Exception ex) {
                JOptionPane.showMessageDialog(
                        frame != null ? frame : Main.frame,
                        "Unable to inspect the current domain model for Cartesian generation.\n" + ex.getMessage(),
                        "Cartesian Scenario Generation",
                        JOptionPane.ERROR_MESSAGE
                );
                continue;
            }

            if (!cartesianPreview.exceedsScenarioLimit()) {
                return new CartesianGenerationOptions(prefixField.getText(), levels);
            }

            JOptionPane.showMessageDialog(
                    frame != null ? frame : Main.frame,
                    "Requested generation exceeds the current limit of "
                            + AutomaticScenarioGeneration.maxGeneratedScenarioModels()
                            + " scenario models.\nReduce the levels per sampled variable and try again.",
                    "Cartesian Scenario Generation",
                    JOptionPane.WARNING_MESSAGE
            );
        }
    }

    private String formatExpandedVariableRange(int minExpandedVariables, int maxExpandedVariables) {
        if (minExpandedVariables == maxExpandedVariables) {
            return Integer.toString(maxExpandedVariables);
        }
        return minExpandedVariables + " to " + maxExpandedVariables;
    }

    private record CartesianGenerationOptions(String prefix, int levelsPerVariable) {
    }

    private int getSelectedModelRow() {
        if (table == null) {
            return -1;
        }
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            return -1;
        }
        return table.convertRowIndexToModel(viewRow);
    }

    private List<Integer> getSelectedModelRows() {
        List<Integer> rows = new ArrayList<>();
        if (table == null) {
            return rows;
        }

        int[] selectedViewRows = table.getSelectedRows();
        for (int selectedViewRow : selectedViewRows) {
            if (selectedViewRow >= 0) {
                rows.add(table.convertRowIndexToModel(selectedViewRow));
            }
        }
        return rows;
    }

    private List<String> getSelectedScenarioNames() {
        List<String> scenarioNames = new ArrayList<>();
        for (int row : getSelectedModelRows()) {
            if (row >= 0 && row < model.getRowCount()) {
                scenarioNames.add((String) model.getValueAt(row, 0));
            }
        }
        return scenarioNames;
    }

    private void reloadTableData() {
        reloadTableData(true);
    }

    private void reloadTableData(boolean syncArtifacts) {
        if (model == null) {
            return;
        }

        model.setRowCount(0);
        List<String[]> dataList = getJsonData();
        for (String[] arr : dataList) {
            model.addRow(arr);
        }

        if (syncArtifacts) {
            synchronizeScenarioArtifactsAsync(dataList);
        }
    }

    private void synchronizeScenarioArtifactsAsync(List<String[]> dataList) {
        List<String[]> snapshot = new ArrayList<>();
        for (String[] row : dataList) {
            snapshot.add(row == null ? null : row.clone());
        }

        if (artifactSyncWorker != null && !artifactSyncWorker.isDone()) {
            artifactSyncWorker.cancel(true);
        }

        artifactSyncWorker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws Exception {
                ScenarioArtifactSync.syncCurrentProject(snapshot);
                return null;
            }

            @Override
            protected void done() {
                if (isCancelled()) {
                    return;
                }
                try {
                    get();
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    cause.printStackTrace();
                    JOptionPane.showMessageDialog(
                            frame != null ? frame : Main.frame,
                            "Scenario exports could not be rebuilt.\n" + cause.getMessage(),
                            "Scenario Exports",
                            JOptionPane.WARNING_MESSAGE
                    );
                }
            }
        };
        artifactSyncWorker.execute();
    }

    private void focusScenarioListWindow() {
        if (frame == null) {
            return;
        }
        frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
        frame.repaint();
    }

    private void openSelectedScenario() {
        int row = getSelectedModelRow();
        if (row < 0) {
            return;
        }

        String scenarioName = (String) model.getValueAt(row, 0);
        String projectName = EditorContext.getInstance().getProjName();
        File scenarioDirectory = new File(EditorContext.getInstance().getProjectDir(), scenarioName);
        File scenarioTree = new File(scenarioDirectory, projectName + ".xml");
        File scenarioGraph = new File(scenarioDirectory, projectName + "Graph.xml");

        if (!scenarioTree.exists() || !scenarioGraph.exists()) {
            JOptionPane.showMessageDialog(
                    frame != null ? frame : Main.frame,
                    "Scenario files are missing for " + scenarioName + ".\n"
                            + "Expected:\n"
                            + scenarioTree.getAbsolutePath() + "\n"
                            + scenarioGraph.getAbsolutePath(),
                    "Open Scenario",
                    JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        try {
            DynamicTree.varMap = ArrayListMultimap.create();
            System.out.println("Selected file: " + scenarioName);

            EditorContext.getInstance().setCurrentScenario(scenarioName);
            EditorContext.getInstance().setNewFileName(projectName);

            nodeNumber = 1;
            JtreeToGraphGeneral.openExistingProject(projectName, projectName);

            undoManager = new mxUndoManager();
            sesview.textArea.setText("");
            Console.consoleText.setText(">>");
            Variable.setNullToAllRows();
            Constraint.setNullToAllRows();
            Behaviour.setNullToAllRows();

            ODMEEditor.graphWindow.setTitle(scenarioName);
            ODMEEditor.changePruneColor();
            ODMEEditor.updateState();
            XmlUtils.showViewer(
                    EditorContext.getInstance().getFileLocation(),
                    EditorContext.getInstance().getProjName(),
                    "xmlforxsd.xml",
                    XmlUtils.sesview
            );
        }
        catch (Exception ex) {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(
                    frame != null ? frame : Main.frame,
                    "Unable to open scenario " + scenarioName + ".\n" + ex.getMessage(),
                    "Open Scenario",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }
    
    private boolean deleteFolder(File folder) {
        File[] files = folder.listFiles();
        boolean success = true;
        if(files!=null) {
            for(File f: files) {
                if(f.isDirectory()) {
                    success &= deleteFolder(f);
                } else {
                    success &= f.delete();
                }
            }
        }
        return success & (!folder.exists() || folder.delete());
    }

    private void deleteSelectedScenarios() {
        List<String> selectedScenarios = getSelectedScenarioNames();
        if (selectedScenarios.isEmpty()) {
            JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                    "Select one or more scenarios to delete.",
                    "Delete Selected Scenarios",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        deleteScenarios(selectedScenarios, "Delete Selected Scenarios");
    }

    private void deleteGeneratedScenarios() {
        List<String> generatedScenarios = new ArrayList<>();
        for (String[] scenario : getJsonData()) {
            if (isGeneratedScenarioRecord(scenario)) {
                generatedScenarios.add(scenario[0]);
            }
        }

        if (generatedScenarios.isEmpty()) {
            JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                    "No automatically generated scenarios were found.",
                    "Delete Generated Scenarios",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        deleteScenarios(generatedScenarios, "Delete Generated Scenarios");
    }

    private void deleteScenarios(List<String> requestedScenarioNames, String title) {
        Set<String> uniqueRequestedNames = new LinkedHashSet<>(requestedScenarioNames);
        List<String> deletableScenarios = new ArrayList<>();
        List<String> skippedScenarios = new ArrayList<>();

        for (String scenarioName : uniqueRequestedNames) {
            if (scenarioName == null || scenarioName.isBlank()) {
                continue;
            }
            if (isProtectedScenario(scenarioName)) {
                skippedScenarios.add(scenarioName);
                continue;
            }
            deletableScenarios.add(scenarioName);
        }

        if (deletableScenarios.isEmpty()) {
            JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                    buildSkippedMessage(skippedScenarios, "Nothing was deleted."),
                    title,
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        int dialogResult = JOptionPane.showConfirmDialog(
                frame != null ? frame : Main.frame,
                buildDeleteConfirmationMessage(deletableScenarios, skippedScenarios),
                title,
                JOptionPane.YES_NO_OPTION);
        if (dialogResult != JOptionPane.YES_OPTION) {
            return;
        }

        List<String> deletedScenarios = new ArrayList<>();
        List<String> failedScenarios = new ArrayList<>();
        for (String scenarioName : deletableScenarios) {
            File scenarioFolder = new File(EditorContext.getInstance().getProjectDir(), scenarioName);
            if (!scenarioFolder.exists() || deleteFolder(scenarioFolder)) {
                deletedScenarios.add(scenarioName);
            } else {
                failedScenarios.add(scenarioName);
            }
        }

        if (!deletedScenarios.isEmpty()) {
            deleteFromJson(new LinkedHashSet<>(deletedScenarios));
        } else {
            reloadTableData();
        }

        JOptionPane.showMessageDialog(frame != null ? frame : Main.frame,
                buildDeleteResultMessage(deletedScenarios, skippedScenarios, failedScenarios),
                title,
                failedScenarios.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }

    private boolean isProtectedScenario(String scenarioName) {
        return "InitScenario".equals(scenarioName)
                || scenarioName.equals(EditorContext.getInstance().getCurrentScenario());
    }

    private boolean isGeneratedScenario(String scenarioName) {
        return isGeneratedScenarioRecord(scenarioName, null);
    }

    static boolean isGeneratedScenarioRecord(String[] scenarioRow) {
        if (scenarioRow == null || scenarioRow.length == 0) {
            return false;
        }

        String scenarioName = scenarioRow[0];
        String remarks = scenarioRow.length > 2 ? scenarioRow[2] : null;
        return isGeneratedScenarioRecord(scenarioName, remarks);
    }

    static boolean isGeneratedScenarioRecord(String scenarioName, String remarks) {
        if (scenarioName != null
                && (scenarioName.startsWith("AutoScenario_") || scenarioName.startsWith("CartesianScenario_"))) {
            return true;
        }

        return remarks != null
                && remarks.startsWith("Automatically generated specialization combination:");
    }

    private String buildDeleteConfirmationMessage(List<String> deletableScenarios, List<String> skippedScenarios) {
        StringBuilder message = new StringBuilder();
        message.append("Delete ").append(deletableScenarios.size()).append(" scenario(s)?");
        message.append("\n\n");
        appendScenarioPreview(message, "Will delete", deletableScenarios);
        if (!skippedScenarios.isEmpty()) {
            message.append("\n\n");
            appendScenarioPreview(message, "Will skip", skippedScenarios);
        }
        return message.toString();
    }

    private String buildDeleteResultMessage(List<String> deletedScenarios,
                                            List<String> skippedScenarios,
                                            List<String> failedScenarios) {
        StringBuilder message = new StringBuilder();
        message.append("Deleted ").append(deletedScenarios.size()).append(" scenario(s).");

        if (!skippedScenarios.isEmpty()) {
            message.append("\n\n");
            appendScenarioPreview(message, "Skipped", skippedScenarios);
        }
        if (!failedScenarios.isEmpty()) {
            message.append("\n\n");
            appendScenarioPreview(message, "Failed", failedScenarios);
        }

        return message.toString();
    }

    private String buildSkippedMessage(List<String> skippedScenarios, String prefix) {
        StringBuilder message = new StringBuilder(prefix);
        if (!skippedScenarios.isEmpty()) {
            message.append("\n\n");
            appendScenarioPreview(message, "Skipped", skippedScenarios);
        }
        return message.toString();
    }

    private void appendScenarioPreview(StringBuilder target, String label, List<String> scenarios) {
        target.append(label).append(":");
        int previewCount = Math.min(scenarios.size(), 10);
        for (int i = 0; i < previewCount; i++) {
            target.append("\n- ").append(scenarios.get(i));
        }
        if (scenarios.size() > previewCount) {
            target.append("\n- ... and ").append(scenarios.size() - previewCount).append(" more");
        }
    }
    
    @SuppressWarnings("unchecked")
	private void deleteFromJson(Set<String> scenariosToDelete) {
    	List<String[]> dataList = getJsonData();
		
		JSONArray ja = new JSONArray();
		for (String[] arr: dataList) {
			JSONObject jo = new JSONObject();
			if (scenariosToDelete.contains(arr[0])) {
				continue;
			}
			else {
				jo.put("name", arr[0]);
				jo.put("risk", arr[1]);
				jo.put("remarks", arr[2]);
				
				JSONObject jom = new JSONObject();
				jom.put("scenario", jo);
				ja.add(jom);
			}
		}
		
		try {
	         FileWriter file = new FileWriter(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/scenarios.json");
	         file.write(ja.toJSONString());
	         file.close();
	      } catch (IOException e) {
	         e.printStackTrace();
             JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
             return;
	      }

		reloadTableData();
    }


	private void performStructuralCoverage(){
		StructuralCoverageDialog.open(Main.frame, getScenarioJsonData());
	}

	public List<String[]> getScenarioJsonData() {
		JSONParser jsonParser = new JSONParser();
		List<String[]> dataList = new ArrayList<String[]>();
		System.out.println("fileLocation = " + EditorContext.getInstance().getFileLocation());
		try (FileReader reader = new FileReader(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() +  "/scenarios.json")){
			Object obj = null;
			try {
				obj = jsonParser.parse(reader);
			} catch (org.json.simple.parser.ParseException e) {
				e.printStackTrace();
                JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return dataList;
			}

			JSONArray data = (JSONArray) obj;

			for (Object dtObj:data) {
				dataList.add(parseObject((JSONObject)dtObj));
			}
		} catch (FileNotFoundException e) {
			e.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
		} catch (IOException e) {
			e.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
		}
		return dataList;
	}


	private List<String[]> getJsonData() {
    	JSONParser jsonParser = new JSONParser();
    	List<String[]> dataList = new ArrayList<String[]>();
    	
        try (FileReader reader = new FileReader(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/scenarios.json")){

            Object obj = null;
			try {
				obj = jsonParser.parse(reader);
			} 
			catch (org.json.simple.parser.ParseException e) {
				e.printStackTrace();
                JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return dataList;
			}
			
            JSONArray data = (JSONArray) obj;

            for (Object dtObj:data) {
            	dataList.add(parseObject((JSONObject)dtObj));
            }
        } 
        catch (FileNotFoundException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        } 
        catch (IOException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        } 
    	
    	return dataList;
    }
    
    private String[] parseObject(JSONObject obj) {
        JSONObject dataObject = (JSONObject) obj.get("scenario");
        
        String name = (String) dataObject.get("name");   
        String risk = (String) dataObject.get("risk");  
        String remarks = (String) dataObject.get("remarks");
        
        String[] arr = {name, risk, remarks};
        
        return arr;
    }
    
    @SuppressWarnings("unchecked")
	public void updateTableData(String name, String risk, String remarks) {
    	JTextField nameField = new JTextField();
    	JTextField riskField = new JTextField();
    	JTextField remarksField = new JTextField();

    	nameField.setEnabled(false);
    	
    	nameField.setText(name);
    	riskField.setText(risk);
    	remarksField.setText(remarks);


    	Object[] message = {"Scenario Name:", nameField, "Risk:", riskField, "Remarks:", remarksField};

    	int option = JOptionPane
    			.showConfirmDialog(Main.frame, message, "Update Scenario", JOptionPane.OK_CANCEL_OPTION,
    			JOptionPane.PLAIN_MESSAGE);

    	if (option == JOptionPane.OK_OPTION) {
    			name = nameField.getText();
    			risk = riskField.getText();
    			remarks = remarksField.getText();
    			
    			List<String[]> dataList = getJsonData();
    			
    			JSONArray ja = new JSONArray();
    			for (String[] arr: dataList) {
    				JSONObject jo = new JSONObject();
    				if (arr[0].equals(name)) {
    					jo.put("name", name);
    					jo.put("risk", risk);
    					jo.put("remarks", remarks);
    					
    					JSONObject jom = new JSONObject();
    					jom.put("scenario", jo);
    					ja.add(jom);
    				}
    				else {
    					jo.put("name", arr[0]);
    					jo.put("risk", arr[1]);
    					jo.put("remarks", arr[2]);
    					
    					JSONObject jom = new JSONObject();
    					jom.put("scenario", jo);
    					ja.add(jom);
    				}
    			}
    			
    			try {
    		         FileWriter file = new FileWriter(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/scenarios.json");
    		         file.write(ja.toJSONString());
    		         file.close();
    		      } catch (IOException e) {
    		         e.printStackTrace();
    		      }

    			reloadTableData();
    	}	
    }
}
