package odme.controller;

import java.awt.Color;
import java.awt.Desktop;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Scanner;
import java.util.function.BiConsumer;

import javax.imageio.ImageIO;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.filechooser.FileNameExtensionFilter;

import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

import com.google.common.collect.ArrayListMultimap;
import com.mxgraph.util.mxCellRenderer;
import com.mxgraph.util.mxUndoManager;

import odme.core.EditorContext;
import odme.jtreetograph.JtreeToGraphGeneral;
import odme.jtreetograph.JtreeToGraphModify;
import odme.jtreetograph.JtreeToGraphVariables;
import odme.module.importFromCameo.FileImporter;
import odme.application.PluginRunner;
import odme.application.ProjectSession;
import odme.odmeeditor.About;
import odme.odmeeditor.BehaviourList;
import odme.odmeeditor.Console;
import odme.odmeeditor.Constraint;
import odme.odmeeditor.DynamicTree;
import odme.odmeeditor.Execution;
import odme.odmeeditor.Main;
import odme.odmeeditor.NewProject;
import odme.odmeeditor.ODDManager;
import odme.odmeeditor.ODMEEditor;
import odme.odmeeditor.OperationalScenarioDialog;
import odme.odmeeditor.OperationalScenarios;
import odme.odmeeditor.ProjectTree;
import odme.odmeeditor.ScenarioList;
import odme.odmeeditor.Variable;
import odme.odmeeditor.BackgroundTaskRunner;
import odme.odmeeditor.ProjectLoadData;

import static odme.odmeeditor.XmlUtils.sesview;

public class MenuController {
    
    private final JFrame mainFrame;
    private final BiConsumer<String, Integer> message;

    public MenuController(JFrame mainFrame) {
        this(mainFrame, (text, type) -> JOptionPane.showMessageDialog(mainFrame, text,
                type == JOptionPane.ERROR_MESSAGE ? "Error" : "ODME", type));
    }

    public MenuController(JFrame mainFrame, BiConsumer<String, Integer> message) {
        this.mainFrame = mainFrame;
        this.message = message;
    }

    public void executeMenuAction(String action) {
        Runnable command = actionFor(action);
        if (command == null) {
            message.accept(action + " is not available yet.", JOptionPane.INFORMATION_MESSAGE);
        } else {
            command.run();
        }
    }

    public Runnable actionFor(String action) {
        return switch (action) {
            case "Save" -> () -> ODMEEditor.saveFunc(true, message);
            case "Operational Scenario Editor" -> this::openOperationalScenarios;
            case "Save Scenario" -> this::saveScenario;
            case "Scenarios List" -> () -> new ScenarioList().createScenarioListWindow();
            case "Execution" -> this::openExecutionWindow;
            case "New Project" -> this::newFunc;
            case "Open" -> this::openFunc;
            case "Save As" -> this::saveAsFunc;
            case "Save as PNG" -> this::saveAsPNGFunc;
            case "Import Template" -> this::importFunc;
            case "Sync Behaviour" -> () -> new BehaviourList().createScenarioListWindow();
            case "Save as Template" -> this::exportFunc;
            case "Import From Cameo" -> this::cImportFunc;
            case "Exit" -> () -> System.exit(1);
            case "Manual", "User Manual" -> this::manualFunc;
            case "About" -> () -> new About().aboutGUI();
            case "Generate OD", "ODD Manager" -> () -> openODDManager(action);
            case "Run Python Plugin..." -> this::runPythonPlugin;
            default -> null;
        };
    }

    private void openOperationalScenarios() {
        var context = EditorContext.getInstance();
        String name = context.getProjName();
        String location = context.getFileLocation();
        if (name != null && !name.isBlank() && location != null && !location.isBlank()) {
            Path project = Path.of(location, name);
            // Startup creates an empty Main directory even before a project is opened.
            boolean placeholder = "Main".equals(name) && !"Main".equals(ProjectTree.projectName)
                    && !Files.isRegularFile(project.resolve("Main.xml"));
            if (Files.isDirectory(project) && !placeholder) {
                OperationalScenarioDialog.open(mainFrame, project, name);
                return;
            }
        }
        message.accept("Open or save a project first.", JOptionPane.INFORMATION_MESSAGE);
    }

    private void cImportFunc() {
        FileImporter fileImporter = new FileImporter();
        fileImporter.showImportDialog(mainFrame);
    }

    private void openODDManager(String mode) {
        if (!ODMEEditor.updateState()) return;
        ODDManager nt=new ODDManager(mode);
        JFrame jd = new JFrame();
        jd.getContentPane().add(nt);
        jd.pack();
        jd.setVisible(true);
        jd.setLocationRelativeTo(null);
    }

    @SuppressWarnings("unchecked")
    private void saveScenario() {
        JSONParser jsonParser = new JSONParser();
        try (FileReader reader = new FileReader(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/scenarios.json")){
            Object obj = null;
            try {
                obj = jsonParser.parse(reader);
            } 
            catch (org.json.simple.parser.ParseException e) {
                e.printStackTrace();
                JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            
            JSONArray data = (JSONArray) obj;
            JTextField nameField = new JTextField();
            nameField.setText("Scenario" + Integer.toString(data.size()+1));
            Object[] message = {"Scenario Name:", nameField};

            int option = JOptionPane
                    .showConfirmDialog(Main.frame, message, "Create Scenario", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            
            if (option == JOptionPane.OK_OPTION) {
                if (!createScenario(nameField.getText())) return;
                JSONObject jo = new JSONObject();
                jo.put("name", nameField.getText());
                jo.put("risk", "");
                jo.put("remarks", "");
                JSONObject jom = new JSONObject();
                jom.put("scenario", jo);
                data.add(jom);
            } else {
                return;
            }
            
            try {
                 FileWriter file = new FileWriter(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/scenarios.json");
                 file.write(data.toJSONString());
                 file.close();
                 ODMEEditor.graphWindow.setTitle(nameField.getText());
              } catch (IOException e) {
                 e.printStackTrace();
                 JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                 return;
              }
        } 
        catch (FileNotFoundException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        } catch (IOException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
    
    private boolean createScenario(String name) {
        var context = EditorContext.getInstance();
        String previous = context.getCurrentScenario();
        context.setCurrentScenario(name);
        if (!ODMEEditor.updateState()) {
            context.setCurrentScenario(previous);
            ODMEEditor.treePanel.useWorkingDirectory();
            return false;
        }
        ODMEEditor.changePruneColor();
        return true;
    }

    private void newFunc() {
        DynamicTree.varMap = ArrayListMultimap.create();
        NewProject newProject = new NewProject();
        newProject.createNewProjectWindow();
        JtreeToGraphVariables.undoManager = new mxUndoManager();
    }
    
    private void openFunc() {
        JFileChooser fileChooser = new JFileChooser(ODMEEditor.repFslas);
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fileChooser.setAcceptAllFileFilterUsed(false);
        fileChooser.setCurrentDirectory(new File(ODMEEditor.repFslas));

        int result = fileChooser.showOpenDialog(Main.frame);
        if (result == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            String fileName = selectedFile.getName();
            String oldProjectTreeProjectName = EditorContext.getInstance().getProjName();
            boolean wasScenarioMode = "pes".equals(EditorContext.getInstance().getToolMode());
            BackgroundTaskRunner.run(mainFrame, "Open Project", "Loading " + fileName + "...",
                    () -> ProjectLoadData.load(selectedFile.toPath(), fileName),
                    loaded -> {
                        // Commit context only after every input has loaded successfully.
                        EditorContext context = EditorContext.getInstance();
                        context.setToolMode("ses");
                        context.setFileLocation(selectedFile.getParentFile().getAbsolutePath());
                        ODMEEditor.fileLocation = context.getFileLocation();
                        JtreeToGraphGeneral.applyLoadedProject(loaded, oldProjectTreeProjectName);
                        JtreeToGraphVariables.undoManager = new mxUndoManager();
                        ODMEEditor.undoJtree.discardAllEdits();
                        sesview.textArea.setText("");
                        Console.consoleText.setText(">>");
                        if (wasScenarioMode) {
                            ODMEEditor.applyGuiSES();
                        }
                        ODMEEditor.graphWindow.setTitle(fileName);
                    });
        }
    }
    
    private void saveAsFunc() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setCurrentDirectory(new File(EditorContext.getInstance().getFileLocation()));
        int result = fileChooser.showSaveDialog(Main.frame);
        if (result == JFileChooser.APPROVE_OPTION) {
            File selected = fileChooser.getSelectedFile().getAbsoluteFile();
            var context = EditorContext.getInstance();
            String oldLocation = context.getFileLocation();
            String oldName = context.getProjName();
            String oldFilename = context.getNewFileName();
            String newName = selected.getName();
            context.setFileLocation(selected.getParent());
            context.setProjName(newName);
            context.setNewFileName(newName);
            ODMEEditor.projectPanel.changeCurrentProjectFileName(newName, oldName);
            if (!ODMEEditor.saveFunc(false, message)) {
                context.setFileLocation(oldLocation);
                context.setProjName(oldName);
                context.setNewFileName(oldFilename);
                ODMEEditor.projectPanel.changeCurrentProjectFileName(oldName, newName);
                return;
            }
            ProjectTree.projectName = newName;
            ODMEEditor.fileLocation = "ses".equals(context.getToolMode())
                    ? context.getFileLocation() : context.getProjectDir();
            try {
                OperationalScenarios.copyForSaveAs(Path.of(oldLocation, oldName), selected.toPath());
                message.accept("Saved Successfully.", JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException | SecurityException ex) {
                message.accept("Project saved, but could not copy operational_scenarios.json. " + ex.getMessage(),
                        JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    private void saveAsPNGFunc() {
        // remove border nodes
        JtreeToGraphVariables.graph.getModel().beginUpdate();
        Object position = JtreeToGraphVariables.graphComponent.getCellAt(0, 50000);
        JtreeToGraphVariables.graph.removeCells(new Object[]{position});
        position = JtreeToGraphVariables.graphComponent.getCellAt(50000, 0);
        JtreeToGraphVariables.graph.removeCells(new Object[]{position});
        JtreeToGraphVariables.graph.getModel().endUpdate();

        try{
            BufferedImage image = mxCellRenderer.createBufferedImage(JtreeToGraphVariables.graph, null, 1, Color.WHITE, true, null);
            String path = EditorContext.getInstance().getWorkingDir() + "/graph.png";
                
            ImageIO.write(image, "PNG", new File(path));
            JOptionPane.showMessageDialog(Main.frame, "Saved Successfully.", "Save PNG", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception e) {
            System.out.println("Error:" + e);
            JOptionPane.showMessageDialog(Main.frame, "Error:" + e, "Error", JOptionPane.ERROR_MESSAGE);
        }
        
        // add border nodes again
        JtreeToGraphVariables.graph.getModel().beginUpdate();
        JtreeToGraphVariables.graph.insertVertex(JtreeToGraphVariables.parent, "hideV", "End of Canvas", 0, 50000, 80, 30, "Entity");
        JtreeToGraphVariables.graph.insertVertex(JtreeToGraphVariables.parent, "hideH", "End of Canvas", 50000, 0, 80, 30, "Entity");
        JtreeToGraphVariables.graph.getModel().endUpdate(); 
    }

    private void importFunc() {
        odme.odmeeditor.ImportProject impProj = new odme.odmeeditor.ImportProject();
        impProj.importProject();
    }

    private void exportFunc() {
        ToolbarController.validation();
        String fileName = EditorContext.getInstance().getProjName(); 
        JFileChooser fileChooser = new JFileChooser();
        FileNameExtensionFilter xmlfilter = new FileNameExtensionFilter("xml files (*.xml)", "xml");
        fileChooser.setFileFilter(xmlfilter);
        fileChooser.setSelectedFile(new File(fileName)); 
        fileChooser.setCurrentDirectory(new File(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName()));
        int result = fileChooser.showSaveDialog(Main.frame);
        if (result == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            PrintWriter f0 = null;
            try {
                f0 = new PrintWriter(new FileWriter(selectedFile.getAbsolutePath() + ".xml"));
            } catch (IOException e1) {
                e1.printStackTrace();
                JOptionPane.showMessageDialog(null, "An error occurred: " + e1.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            Scanner in = null;
            try {
                in = new Scanner(new File(EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/xmlforxsd.xml"));
            } catch (FileNotFoundException e2) {
                e2.printStackTrace();
                JOptionPane.showMessageDialog(null, "An error occurred: " + e2.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            while (in.hasNext()) { 
                String line = in.nextLine();
                f0.println(line);
            }
            in.close();
            f0.close();
        }
    }

    private void manualFunc() {
        if (!Desktop.isDesktopSupported()) {
            JOptionPane.showMessageDialog(
                    mainFrame,
                    "Desktop integration is not available on this system.",
                    "Manual",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        try {
            File manualFile = extractResourceToTempFile("docs/manual.pdf", ".pdf");
            Desktop.getDesktop().open(manualFile);
            return;
        } catch (IOException primaryError) {
            try {
                File manualHtml = extractResourceToTempFile("docs/manual-source.html", ".html");
                Desktop.getDesktop().browse(manualHtml.toURI());
                return;
            } catch (IOException fallbackError) {
                fallbackError.addSuppressed(primaryError);
                fallbackError.printStackTrace();
                JOptionPane.showMessageDialog(
                        mainFrame,
                        "Unable to open the bundled manual.\n" + fallbackError.getMessage(),
                        "Manual",
                        JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private File extractResourceToTempFile(String resourcePath, String suffix) throws IOException {
        try (InputStream resourceStream = ODMEEditor.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (resourceStream == null) {
                throw new IOException("Resource not found: " + resourcePath);
            }

            Path tempFile = Files.createTempFile("odme-manual-", suffix);
            Files.copy(resourceStream, tempFile, StandardCopyOption.REPLACE_EXISTING);
            tempFile.toFile().deleteOnExit();
            return tempFile.toFile();
        }
    }

    private void openExecutionWindow() {
        Execution executionWindow = new Execution();
        executionWindow.setVisible(true);
    }

    private void runPythonPlugin() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileFilter(new FileNameExtensionFilter("Python scripts (*.py)", "py"));
        fileChooser.setCurrentDirectory(new File(System.getProperty("user.dir")));

        int result = fileChooser.showOpenDialog(mainFrame);
        if (result != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File selectedScript = fileChooser.getSelectedFile();
        String fileLocation = EditorContext.getInstance().getFileLocation();
        String projName = EditorContext.getInstance().getProjName();

        if (fileLocation == null || projName == null) {
            JOptionPane.showMessageDialog(mainFrame,
                "No project is open. Open a project first.",
                "Plugin Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        java.nio.file.Path projectDir = java.nio.file.Path.of(fileLocation, projName);
        ProjectSession session = new ProjectSession(
            projName, projName, projectDir);

        Console.consoleText.append("\n>> Running plugin: " + selectedScript.getName() + "\n");

        javax.swing.SwingWorker<PluginRunner.PluginResult, String> worker =
            new javax.swing.SwingWorker<>() {
                @Override
                protected PluginRunner.PluginResult doInBackground() throws Exception {
                    PluginRunner runner = new PluginRunner();
                    return runner.run(
                        selectedScript.toPath(), session,
                        java.util.List.of(), java.util.List.of(),
                        null, null, null, null,
                        line -> publish(line));
                }

                @Override
                protected void process(java.util.List<String> chunks) {
                    for (String line : chunks) {
                        Console.consoleText.append(line + "\n");
                    }
                }

                @Override
                protected void done() {
                    try {
                        PluginRunner.PluginResult pluginResult = get();
                        Console.consoleText.append("\n>> Plugin finished (exit code: "
                            + pluginResult.exitCode() + ")\n");
                        if (!pluginResult.verdicts().isEmpty()) {
                            Console.consoleText.append(">> Imported "
                                + pluginResult.verdicts().size() + " verdicts\n");
                        }
                    } catch (Exception e) {
                        Console.consoleText.append("\n>> Plugin error: " + e.getMessage() + "\n");
                    }
                }
            };
        worker.execute();
    }
}
