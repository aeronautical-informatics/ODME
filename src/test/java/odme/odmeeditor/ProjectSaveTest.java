package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import com.mxgraph.view.mxGraph;
import odme.controller.MenuController;
import odme.core.EditorContext;
import odme.core.UndoableTreeModel;
import odme.domain.transform.XsdParser;
import odme.jtreetograph.JtreeToGraphGeneral;
import odme.jtreetograph.JtreeToGraphVariables;
import odme.sampling.ScenarioParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JOptionPane;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectSaveTest {
    private static final List<String> OUTPUTS = List.of("Demo.ssdvar", "Demo.ssdcon", "Demo.ssdbeh",
            "Demo.ssdflag", "DemoGraph.xml", "projectTree.xml", "DemoProject.xml", "graphxml.xml",
            "graphxmluniformity.xml", "Demo.xml");
    @TempDir Path temp;
    private Path project;
    private final EditorContext context = EditorContext.getInstance();
    private final String location = context.getFileLocation(), name = context.getProjName(),
            mode = context.getToolMode(), scenario = context.getCurrentScenario(), filename = context.getNewFileName();
    private final mxGraph oldGraph = JtreeToGraphVariables.graph;
    private final UndoableTreeModel oldTreeModel = DynamicTree.treeModel;
    private final String oldProjectName = ProjectTree.projectName;
    private final DynamicTree oldTree = ODMEEditor.treePanel;
    private final ProjectTree oldProject = ODMEEditor.projectPanel;
    private final Multimap<TreePath, String> variables = DynamicTree.varMap,
            constraints = DynamicTree.constraintsList, behaviours = DynamicTree.behavioursList;
    private final List<String> successes = new ArrayList<>(), errors = new ArrayList<>();
    private final MenuController menu = new MenuController(null, (message, type) -> {
        if (type == JOptionPane.ERROR_MESSAGE) errors.add(message);
        else successes.add(message);
    });

    @BeforeEach
    void setup() throws Exception {
        project = Files.createDirectory(temp.resolve("Demo"));
        context.setFileLocation(temp.toString());
        context.setProjName("Demo");
        context.setNewFileName("Demo");
        context.setToolMode("ses");
        context.setCurrentScenario("Approach");
        DynamicTree.varMap = ArrayListMultimap.create();
        DynamicTree.constraintsList = ArrayListMultimap.create();
        DynamicTree.behavioursList = ArrayListMultimap.create();
        ODMEEditor.treePanel = new DynamicTree();
        ODMEEditor.projectPanel = new ProjectTree();
        mxGraph graph = new mxGraph();
        JtreeToGraphVariables.graph = graph;
        Object parent = graph.getDefaultParent();
        Object root = graph.insertVertex(parent, "rootnode", "Scenario", 0, 0, 80, 30);
        Object plane = graph.insertVertex(parent, "plane", "Plane", 10, 20, 80, 30);
        graph.insertEdge(parent, "edge", "", root, plane);
    }

    @AfterEach
    void restore() {
        context.setFileLocation(location);
        context.setProjName(name);
        context.setNewFileName(filename);
        context.setToolMode(mode);
        context.setCurrentScenario(scenario);
        DynamicTree.treeModel = oldTreeModel;
        ProjectTree.projectName = oldProjectName;
        ODMEEditor.treePanel = oldTree;
        ODMEEditor.projectPanel = oldProject;
        JtreeToGraphVariables.graph = oldGraph;
        DynamicTree.varMap = variables;
        DynamicTree.constraintsList = constraints;
        DynamicTree.behavioursList = behaviours;
    }

    private TreePath edit() {
        var root = new DefaultMutableTreeNode("Scenario");
        var child = new DefaultMutableTreeNode("Plane");
        root.add(child);
        var path = new TreePath(child.getPath());
        DynamicTree.varMap.put(path, "speed,double,110,90,150");
        DynamicTree.constraintsList.put(path, "speed > 90");
        DynamicTree.behavioursList.put(path, "land");
        return path;
    }

    @Test
    void scenarioXmlAndValidationWriteOnlyInsideTheProject() throws Exception {
        edit();
        for (String toolMode : List.of("pes", "ses")) {
            context.setToolMode(toolMode);
            assertThat(ODMEEditor.prepareXmlForDisplayOrValidation()).isTrue();
            Path working = Path.of(context.getWorkingDir());
            assertThat(Files.readString(working.resolve("xmlforxsd.xml"))).contains("name=\"Plane\"");
            assertThat(Files.size(working.resolve("ses.xsd"))).isPositive();
            try (var entries = Files.list(temp)) {
                assertThat(entries).containsExactly(project);
            }
        }
    }

    @Test
    void preparedModelKeepsItsConstraintsInSchemaAndYaml() throws Exception {
        var plane = edit();
        DynamicTree.constraintsList.put(plane, "@speed <= 140");
        assertThat(ODMEEditor.prepareXmlForDisplayOrValidation()).isTrue();
        ODMEEditor.fileConversion.xmlToXSDConversion();

        Path schema = project.resolve("xsdfromxml.xsd");
        var assertions = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(schema.toFile()).getElementsByTagName("xs:assert");
        assertThat(assertions.getLength()).isEqualTo(2);
        assertThat(assertions.item(0).getAttributes().getNamedItem("test").getNodeValue()).isEqualTo("speed > 90");
        assertThat(assertions.item(1).getAttributes().getNamedItem("test").getNodeValue()).isEqualTo("@speed <= 140");

        var table = new XsdParser().readXsd(schema.toString());
        var root = OddYamlExport.modelTree(JtreeToGraphGeneral.getRootNode());
        String yaml = OddYamlExport.convert(table, root, DynamicTree.varMap,
                DynamicTree.constraintsList, DynamicTree.behavioursList);
        Path output = Files.writeString(project.resolve("Demo.yaml"), yaml);
        assertThat(new ScenarioParser().parse(output.toString()).getConstraint())
                .containsExactly("speed > 90", "@speed <= 140");
    }

    private void checkEdits(ProjectLoadData data) {
        String[] path = {"Scenario", "Plane"};
        assertThat(DynamicTree.getMetadataValues(data.variables(), path)).containsExactly("speed,double,110,90,150");
        assertThat(DynamicTree.getMetadataValues(data.constraints(), path)).containsExactly("speed > 90");
        assertThat(DynamicTree.getMetadataValues(data.behaviours(), path)).containsExactly("land");
        var graph = data.graphModel();
        assertThat(graph.getValue(graph.getCell("rootnode"))).isEqualTo("Scenario");
        assertThat(graph.getValue(graph.getCell("plane"))).isEqualTo("Plane");
        assertThat(graph.getTerminal(graph.getCell("edge"), true)).isSameAs(graph.getCell("rootnode"));
        assertThat(graph.getTerminal(graph.getCell("edge"), false)).isSameAs(graph.getCell("plane"));
    }

    @Test
    void hiddenDistributionSurvivesOpeningAndSavingTheProject() throws Exception {
        String distribution = "wind,distribution,10,0,20,normalDistribution,10,2";
        DynamicTree.varMap.put(edit(), distribution);
        menu.executeMenuAction("Save");
        assertThat(errors).isEmpty();
        var loaded = ProjectLoadData.load(project, "Demo");
        DynamicTree.varMap.clear();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            var variables = new Variable();
            var distributions = new Distribution();
            var behaviour = new odme.behaviour.Behaviour();
            new Constraint();
            var panes = new PanelSplitor().rightPane(variables, distributions, behaviour,
                    new IntraEntityConstraint(), new InterEntityConstraints(), new javax.swing.JTabbedPane());
            assertThat(distributions.getParent()).isNull();
            assertThat(panes.getTopComponent()).isNotNull();
            JtreeToGraphGeneral.applyLoadedProject(loaded, "Demo");
        });
        menu.executeMenuAction("Save");
        assertThat(errors).isEmpty();
        var reopened = ProjectLoadData.load(project, "Demo");
        assertThat(DynamicTree.getMetadataValues(reopened.variables(), new String[]{"Scenario", "Plane"}))
                .containsExactly("speed,double,110,90,150", distribution);
    }

    @Test
    void fileSavePersistsEdits() throws Exception {
        edit();
        menu.executeMenuAction("Save");
        assertThat(errors).isEmpty();
        assertThat(successes).hasSize(1);
        assertThat(snapshot()).containsOnlyKeys(OUTPUTS);
        checkEdits(ProjectLoadData.load(project, "Demo"));
    }

    private Map<String, String> snapshot() throws Exception {
        var files = new TreeMap<String, String>();
        try (var paths = Files.list(project)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                files.put(path.getFileName().toString(), Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
            }
        }
        return files;
    }

    @Test
    void scenarioSaveLeavesProjectUntouched() throws Exception {
        menu.executeMenuAction("Save");
        var before = snapshot();
        assertThat(before).containsOnlyKeys(OUTPUTS);
        context.setToolMode("pes");
        edit();
        menu.executeMenuAction("Save");
        assertThat(errors).isEmpty();
        assertThat(snapshot()).isEqualTo(before);
        checkEdits(ProjectLoadData.load(project.resolve("Approach"), "Demo"));
    }

    @Test
    void savingTwiceKeepsMetadataAndGraph() throws Exception {
        edit();
        menu.executeMenuAction("Save");
        checkEdits(ProjectLoadData.load(project, "Demo"));
        menu.executeMenuAction("Save");
        checkEdits(ProjectLoadData.load(project, "Demo"));
        assertThat(successes).hasSize(2);
        assertThat(errors).isEmpty();
    }

    @Test
    void failedWriteNamesTheFileOnceAndNeverReportsSuccess() throws Exception {
        for (String file : OUTPUTS) {
            Path blocked = project.resolve(file);
            Files.deleteIfExists(blocked);
            Files.createDirectory(blocked);
            errors.clear();
            menu.executeMenuAction("Save");
            assertThat(errors).as(file).singleElement().asString().contains(file).containsPattern(": .+");
            assertThat(successes).isEmpty();
            Files.delete(blocked);
        }
    }
}
