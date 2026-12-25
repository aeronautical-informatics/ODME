package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import com.mxgraph.model.mxICell;
import com.mxgraph.view.mxGraph;
import odme.core.EditorContext;
import odme.core.FileConvertion;
import odme.domain.transform.XsdParser;
import odme.domain.transform.XsdToYamlConverter;
import odme.jtreetograph.JtreeToGraphVariables;
import odme.sampling.Fallback;
import odme.sampling.SamplingManager;
import odme.sampling.SamplingOptions;
import odme.sampling.ScenarioParser;
import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OddYamlExportTest {
    @TempDir Path temp;
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("Scenario");
    private final Multimap<TreePath, String> variables = ArrayListMultimap.create();
    private final Multimap<TreePath, String> constraints = ArrayListMultimap.create();
    private final Multimap<TreePath, String> behaviors = ArrayListMultimap.create();
    private final List<String[]> rows = new ArrayList<>();

    private DefaultMutableTreeNode child(DefaultMutableTreeNode parent, String name) {
        var node = new DefaultMutableTreeNode(name);
        parent.add(node);
        return node;
    }

    private void node(String name) {
        rows.add(new String[]{name, "Node"});
    }

    private void variable(DefaultMutableTreeNode entity, String name) {
        variables.put(new TreePath(entity.getPath()), name + ",double,5,0,10");
        rows.add(new String[]{"  -" + name, "Variable", "double", "0", "10", "speed in m/s"});
    }

    private void constraint(DefaultMutableTreeNode node, String text) {
        constraints.put(new TreePath(node.getPath()), text);
    }

    private String export() {
        return OddYamlExport.convert(rows, root, variables, constraints, behaviors);
    }

    private Scenario parse(String yaml) throws Exception {
        return new ScenarioParser().parse(Files.writeString(temp.resolve("odd.yaml"), yaml).toString());
    }

    private Object at(String yaml, String... path) {
        Object current = new Yaml().load(yaml);
        for (String part : path) {
            assertThat(current).as(part).isInstanceOf(Map.class);
            current = ((Map<?, ?>) current).get(part);
        }
        return current;
    }

    @Test
    void assignsEntityAndAspectConstraintsByFullPath() {
        var top = child(root, "aircraftDec");
        var left = child(top, "Left");
        var nested = child(left, "equipmentDec");
        var sensor = child(nested, "Sensor");
        var other = child(child(child(top, "Right"), "equipmentDec"), "Sensor");
        node("Scenario");
        node("  Left");
        node("    Sensor");
        variable(sensor, "speed");
        node("  Right");
        node("    Sensor");
        variable(other, "speed");
        constraint(top, "@Right_Sensor_speed <= 10");
        constraint(nested, "@Left_Sensor_speed >= 1");
        constraint(sensor, "@speed != 2");
        String yaml = export();
        assertThat(at(yaml, "Scenario", "HasConstraint", "InterConstraint")).isEqualTo("@Right_Sensor_speed <= 10");
        assertThat(at(yaml, "Scenario", "Left", "HasConstraint", "InterConstraint")).isEqualTo("@Left_Sensor_speed >= 1");
        assertThat(at(yaml, "Scenario", "Left", "Sensor", "HasConstraint", "IntraConstraint")).isEqualTo("@speed != 2");
        assertThat(at(yaml, "Scenario", "Right", "Sensor", "HasConstraint")).isNull();
        assertThat(yaml).doesNotContain("aircraftDec", "equipmentDec");
    }

    @Test
    void writesOneScalarAndMultipleExpressionsInModelOrder() throws Exception {
        node("Scenario");
        constraint(root, "true()");
        var aspect = child(root, "aircraftDec");
        constraint(aspect, "3 > 2");
        constraint(aspect, "1 < 2");
        String yaml = export();
        assertThat(at(yaml, "Scenario", "HasConstraint", "IntraConstraint")).isEqualTo("true()");
        assertThat(at(yaml, "Scenario", "HasConstraint", "InterConstraint")).isEqualTo(List.of("3 > 2", "1 < 2"));
        assertThat(yaml).contains("IntraConstraint: \"true()\"", "- \"3 > 2\"");
        assertThat(parse(yaml).getConstraint()).containsExactly("true()", "3 > 2", "1 < 2");
    }

    @Test
    void preservesQuotedTextAndRejectsMalformedConstraints() throws Exception {
        var entity = child(root, "Plane");
        node("Scenario");
        node("  Plane");
        variable(entity, "speed");
        var text = List.of("@speed <= 8", "@speed >= 1 : a # b", "@speed != \"fast\"", "  @speed > 0\nand @speed < 9  ");
        text.forEach(value -> constraint(entity, value));
        assertThat(parse(export()).getConstraint()).containsExactlyElementsOf(text);
        for (String invalid : List.of("null", "[]", "{}", "{Unknown: x}", "{IntraConstraint: [a, 2]}",
                "{InterConstraint: {x: 2}}", "{InterConstraint: []}", "{IntraConstraint: true}")) {
            assertThatThrownBy(() -> parse("Scenario:\n  Plane:\n    HasConstraint: " + invalid))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HasConstraint");
        }
    }

    @Test
    void relocatingSchemaAssertionsDoesNotAffectModelConstraints() throws Exception {
        var context = EditorContext.getInstance();
        String location = context.getFileLocation(), project = context.getProjName(), mode = context.getToolMode();
        var graph = JtreeToGraphVariables.graph;
        try {
            context.setFileLocation(temp.toString());
            context.setProjName("Demo");
            context.setToolMode("ses");
            var model = new mxGraph();
            model.insertVertex(model.getDefaultParent(), "rootnode", "Scenario", 0, 0, 10, 10);
            JtreeToGraphVariables.graph = model;
            Path schema = Files.createDirectory(temp.resolve("Demo")).resolve("xsdfromxml.xsd");
            Files.writeString(schema, """
                    <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema">
                      <xs:element name="Scenario"><xs:complexType><xs:sequence>
                        <xs:assert test="wrong()"/>
                        <xs:element name="Plane"><xs:complexType><xs:attribute name="speed" type="double"/></xs:complexType></xs:element>
                      </xs:sequence></xs:complexType></xs:element>
                    </xs:schema>
                    """);
            var aspect = child(root, "fleetDec");
            variable(child(aspect, "Plane"), "speed");
            constraint(aspect, "@speed > 1");
            rows.clear();
            rows.addAll(new XsdParser().readXsd(schema.toString()));
            String before = export();
            new FileConvertion().placeAssertInRightPosition();
            rows.clear();
            rows.addAll(new XsdParser().readXsd(schema.toString()));
            assertThat(export()).isEqualTo(before).contains("@speed > 1").doesNotContain("wrong()");
        } finally {
            context.setFileLocation(location);
            context.setProjName(project);
            context.setToolMode(mode);
            JtreeToGraphVariables.graph = graph;
        }
    }

    @Test
    void keepsSeveralSpecializationsNestedChoicesAndEmptyOptions() throws Exception {
        var kind = child(root, "kindSpec");
        var plane = child(kind, "Plane");
        child(kind, "Helicopter");
        child(child(root, "routeSpec"), "Approach");
        var weather = child(plane, "weatherSpec");
        child(weather, "Rain");
        child(weather, "Snow");
        for (String name : List.of("Scenario", "  Plane", "    Rain", "    Snow", "  Helicopter", "  Approach")) node(name);
        String yaml = export();
        assertThat(at(yaml, "Scenario", "HasSpecialization", "kindSpec")).isEqualTo(List.of("Plane", "Helicopter"));
        assertThat(at(yaml, "Scenario", "HasSpecialization", "routeSpec")).isEqualTo(List.of("Approach"));
        assertThat(at(yaml, "Scenario", "Plane", "HasSpecialization", "weatherSpec")).isEqualTo(List.of("Rain", "Snow"));
        assertThat(parse(yaml).getParameters()).extracting(Parameter::getName).containsExactly("Plane");
        assertThat(parse(yaml).getParameters().get(0).getOptions()).containsExactly("Rain", "Snow");
    }

    @Test
    void keepsBehaviorAndVariableCommentsSeparate() {
        var plane = child(root, "Plane");
        node("Scenario");
        rows.add(new String[]{"  Plane", "Node", "", "", "", "ownship"});
        variable(plane, "speed");
        behaviors.put(new TreePath(plane.getPath()), "goAround");
        behaviors.put(new TreePath(plane.getPath()), "land");
        rows.add(new String[]{"  -goAround", "Variable", "string", "", "", "keep: \"high\" # 1"});
        rows.add(new String[]{"  -land", "Variable"});
        String yaml = export();
        assertThat(at(yaml, "Scenario", "Plane", "goAround")).isNull();
        assertThat(at(yaml, "Scenario", "Plane", "HasBehavior", "goAround", "comment")).isEqualTo("keep: \"high\" # 1");
        assertThat(at(yaml, "Scenario", "Plane", "speed", "comment")).isEqualTo("speed in m/s");
        assertThat(yaml).containsSubsequence("comment: \"ownship\"", "HasBehavior:", "land:\n", "speed:");
    }

    @Test
    void allFiveHundredSamplesRespectRootAndNestedConstraints() throws Exception {
        String inter = "if (@EgoAC_altitude < 800) then (@EgoAC_altitude >= @IntruderAC_altitude) else true()";
        String intra = "if (@rainIntensity > 5) then (@luminosity < 1000) else true()";
        Scenario scenario = parse("""
                Scenario:
                  HasConstraint:
                    InterConstraint: "%s"
                  EgoAC:
                    altitude: {type: double, min: 0, max: 1000}
                  IntruderAC:
                    altitude: {type: double, min: 0, max: 1000}
                  Environment:
                    HasConstraint:
                      IntraConstraint: "%s"
                    rainIntensity: {type: double, min: 0, max: 10}
                    luminosity: {type: double, min: 0, max: 2000}
                """.formatted(inter, intra));
        assertThat(scenario.getConstraint()).containsExactly(inter, intra);
        var samples = new SamplingManager(1729L).generateSampleRows(scenario, 500, true,
                new SamplingOptions(Fallback.RESAMPLE, 200, 0, 0)).rows();
        assertThat(samples).hasSize(500);
        for (var sample : samples) {
            double ego = Double.parseDouble(sample.get("EgoAC_altitude"));
            double intruder = Double.parseDouble(sample.get("IntruderAC_altitude"));
            double rain = Double.parseDouble(sample.get("Environment_rainIntensity"));
            double light = Double.parseDouble(sample.get("Environment_luminosity"));
            assertThat(ego >= 800 || ego >= intruder).isTrue();
            assertThat(rain <= 5 || light < 1000).isTrue();
        }
    }

    @Test
    void readsExportedModelAndLegacyYamlWithoutAddingParameters() throws Exception {
        var fleet = child(root, "fleetDec");
        var plane = child(fleet, "Plane");
        node("Scenario");
        node("  Plane");
        variable(plane, "speed");
        var baseline = parse(new XsdToYamlConverter().convert(rows));
        constraint(fleet, "@Plane_speed > 0");
        constraint(plane, "@speed < 10");
        behaviors.put(new TreePath(plane.getPath()), "land");
        rows.add(new String[]{"  -land", "Variable", "string"});
        var parsed = parse(export());
        assertThat(parsed.getParameters()).usingRecursiveComparison().isEqualTo(baseline.getParameters());
        assertThat(parsed.getConstraint()).containsExactly("@Plane_speed > 0", "@speed < 10");
        var legacy = new ScenarioParser().parse("examples/odd/RunwaySignClassifier.yaml");
        // In the old five-line example, icao_code has a null value and type is its sibling.
        assertThat(legacy.getParameters()).isEmpty();
        assertThat(legacy.getConstraint()).isEmpty();

        Path example = Path.of("examples/RunwaySignClassifier");
        var data = ProjectLoadData.load(example, "RunwaySignClassifier");
        var tree = OddYamlExport.modelTree((mxICell) data.graphModel().getCell("rootnode"));
        var table = new XsdParser().readXsd(example.resolve("xsdfromxml.xsd").toString());
        String yaml = OddYamlExport.convert(table, tree, data.variables(), data.constraints(), data.behaviours());
        assertThat(yaml).isEqualTo(Files.readString(example.resolve("RunwaySignClassifier.yaml")).replace("\r\n", "\n"));
        assertThat(at(yaml, "RunwaySignClassifier", "HasSpecialization", "pSpec"))
                .isEqualTo(List.of("Environment", "Sensor", "SystemArchitecture"));
        var original = parse(new XsdToYamlConverter().convert(table));
        assertThat(original.getParameters()).hasSize(49);
        assertThat(parse(yaml).getParameters()).usingRecursiveComparison().isEqualTo(original.getParameters());
    }

    @Test
    void missingNodesAndVariablesAreAllReportedWithoutPublishingAFile() throws Exception {
        var left = child(child(root, "Left"), "Sensor");
        var right = child(child(root, "Right"), "Sensor");
        node("Scenario");
        node("  Left");
        node("    Sensor");
        variable(left, "speed");
        node("  Right");
        node("    Sensor");
        variables.put(new TreePath(right.getPath()), "speed,double,5,0,10");
        constraint(right, "@speed > 2");
        constraint(child(child(root, "Missing"), "Sensor"), "1 != 0");
        constraint(root, "@Right_Sensor_speed <= 10");
        Path file = temp.resolve("export.yaml");
        var errors = new ArrayList<String>();
        new FileExport(name -> file, path -> true, path -> { throw new AssertionError(); }, errors::add)
                .save("export.yaml", out -> FileExport.utf8(export()).write(out));
        assertThat(errors).singleElement().asString().contains("@speed > 2", "1 != 0", "@Right_Sensor_speed <= 10");
        assertThat(temp).isEmptyDirectory();
    }
}
