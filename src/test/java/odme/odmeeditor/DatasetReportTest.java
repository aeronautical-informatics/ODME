package odme.odmeeditor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.google.common.collect.LinkedListMultimap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import javax.swing.tree.TreePath;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatasetReportTest {
    private static final String A = "runwaySpec=EDDS_25";
    private static final String B = "runwaySpec=LIRF_16L";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final ArrayNode catalog = JSON.createArrayNode();
    @TempDir Path temp;
    private Path project;

    @BeforeEach
    void start() throws Exception {
        project = Files.createDirectory(temp.resolve("Demo"));
        entry("InitScenario", "", "", "ignored=Yes");
    }

    private void entry(String name, String dataset, String seed, String combination) {
        catalog.addObject().putObject("scenario").put("name", name).put("dataset", dataset)
                .put("seed", seed).put("combination", combination);
    }

    private Path add(String name, String dataset, String seed, String combination, String... values) throws Exception {
        entry(name, dataset, seed, combination);
        Path folder = Files.createDirectory(project.resolve(name));
        var variables = LinkedListMultimap.<TreePath, String>create();
        for (String value : values) {
            variables.put(new TreePath(new String[]{"Root", "Aircraft"}), value);
        }
        try (var out = new ObjectOutputStream(Files.newOutputStream(folder.resolve("Demo.ssdvar")))) {
            out.writeObject(variables);
        }
        return folder;
    }

    private DatasetReport open() throws Exception {
        JSON.writeValue(project.resolve("scenarios.json").toFile(), catalog);
        return DatasetReport.load(project, ScenarioCatalog.load(project));
    }

    private List<String> failures(DatasetReport report, int id) {
        return report.checks().get(id - 1).failures().stream().map(DatasetReport.Failure::name).toList();
    }

    @Test
    void cleanSplitSummarizesDistinctCombinationsSeedsAndSeparationInPriorityOrder() throws Exception {
        add("Z", "Test-Z", "2", B, "x,1");
        add("Second", "training", "10", A, "x,2");
        add("First", "Training", "2", A, "x,3");
        add("Third", "Training", "10", A + "; sky=Rain", "x,4");
        add("V", "VALIDATION", "3", A, "x,5");
        add("V2", "Validation", "3", "sky=Rain; " + A, "x,8");
        Files.createFile(add("D", "Test-A", "3", A, "x,6").resolve("OutputBehaviourxml.xml"));
        Files.createFile(add("Y", "Test-Z", "2", B, "x,7").resolve("OutputBehaviourxml.xml"));
        var report = open();
        assertThat(report.heldOut()).isEmpty();
        assertThat(report.elements()).containsExactlyInAnyOrder(A, B, "sky=Rain");
        report.setHeldOut(List.of(B));
        assertThat(report.checks()).hasSize(6).allMatch(c -> c.result().equals("pass"));
        assertThat(report.rows()).extracting(DatasetReport.Row::name)
                .containsExactly("Training", "Validation", "Test-A", "Test-Z");
        var train = report.rows().get(0);
        assertThat(train.scenarios()).extracting(DatasetReport.Scenario::name)
                .containsExactly("Second", "First", "Third");
        assertThat(train.seeds()).containsExactly("2", "10");
        assertThat(train.combinations()).hasSize(2);
        assertThat(train.shared()).hasSize(2);
        assertThat(report.rows().get(1).shared()).isEqualTo(train.combinations());
        var test = report.rows().get(3);
        assertThat(test.shared()).isEmpty();
        assertThat(test.staticCount()).isOne();
        assertThat(test.dynamicCount()).isOne();
        assertThat(report.rows()).extracting(DatasetReport.Row::separatedBy)
                .containsExactly("", "different seed", "behavior trees", "held-out element: " + B);
    }

    @Test
    void copiedTrainingFolderLeaksBothNamesEvenWithDifferentSeeds() throws Exception {
        Path original = add("Train", "Training", "1", A, "speed,12");
        entry("Copy", "Test", "2", A);
        Path copy = Files.createDirectory(project.resolve("Copy"));
        Files.copy(original.resolve("Demo.ssdvar"), copy.resolve("Demo.ssdvar"));
        assertThat(failures(open(), 3)).containsExactlyInAnyOrder("Train", "Copy");
    }

    @Test
    void comparesEveryDatasetPairAndIgnoresOrderButKeepsValuesAndMultiplicity() throws Exception {
        add("One", "Test-A", "1", A + "; sky=Rain", "x,1", "y,2");
        add("Two", "Reference", "2", "sky=Rain; " + A, "y,2", "x,1");
        add("Three", "Test-B", "3", A + "; sky=Rain", "x,1", "y,3");
        add("Four", "Test-B", "3", A + "; sky=Rain", "x,1", "y,2", "x,1");
        add("Five", "Test-B", "3", B, "x,1", "y,2");
        add("Six", "Test-B", "3", B, "x,1", "y,2");
        var report = open();
        assertThat(failures(report, 3)).containsExactlyInAnyOrder("One", "Two");
        assertThat(report.checks().get(5).result()).isEqualTo("not applicable");
    }

    @Test
    void dynamicScenariosCannotTrainOrValidate() throws Exception {
        Files.createFile(add("T", "TRAINING", "1", A).resolve("OutputBehaviourxml.xml"));
        Files.createFile(add("V", "Validation", "2", B).resolve("OutputBehaviourxml.xml"));
        assertThat(failures(open(), 4)).containsExactlyInAnyOrder("T", "V");
    }

    @Test
    void heldOutChecksUseExactElementsAndUpdateWithoutRereadingFolders() throws Exception {
        add("T", "Training", "1", A + "; sky=Rain");
        add("V", "validation", "2", B + "; sky=Rain");
        add("Dry", "Validation", "2", "sky=Rainy");
        var report = open();
        Files.delete(project.resolve("T/Demo.ssdvar"));
        report.setHeldOut(List.of("sky=Rain"));
        assertThat(failures(report, 5)).containsExactlyInAnyOrder("T", "V");
        report.setHeldOut(List.of());
        assertThat(report.checks().get(4).result()).isEqualTo("not applicable");
        assertThat(report.checks().get(2).result()).isEqualTo("pass");
    }

    @Test
    void sharedSeedRequiresTheSameHeldOutElementInEveryScenario() throws Exception {
        add("Train", "Training", "1", A);
        add("Day", "Test", "1", B + "; light=Day");
        add("Night", "Test", "1", B + "; light=Night");
        var report = open();
        assertThat(failures(report, 6)).containsExactly("Day", "Night");
        report.setHeldOut(List.of("light=Day", "light=Night"));
        assertThat(report.checks().get(5).result()).isEqualTo("fail");
        report.setHeldOut(List.of(B));
        assertThat(report.checks().get(5).result()).isEqualTo("pass");
    }

    @Test
    void listsUnassignedMissingAndUnreadableScenariosAndDuplicateNames() throws Exception {
        entry("Missing", "", "", "");
        entry("Empty", "Test", "", "");
        Files.createDirectory(project.resolve("Empty"));
        Files.writeString(add("Broken", "Test", "", A).resolve("Demo.ssdvar"), "invalid");
        add("Repeated", "Test", "", B);
        entry("Repeated", "Test", "", B);
        var report = open();
        assertThat(failures(report, 1)).containsExactly("Missing");
        assertThat(failures(report, 2)).containsOnly("Repeated");
        assertThat(failures(report, 3)).containsExactlyInAnyOrder("Missing", "Empty", "Broken");
        assertThat(report.checks().get(2).failures()).allMatch(f -> !f.reason().isBlank());
        assertThat(report.rows()).extracting(DatasetReport.Row::name).containsExactly("Test", "Unassigned");
    }

    @Test
    void schemaAndSummaryAgreeForPassingAndFailingXmlWithSpecialCharacters() throws Exception {
        String special = "A & <B> \"quoted\"";
        add("T", "Training", "5", A);
        add("Z", special, "", B + "; note=" + special);
        add("A", special, "5", B);
        var report = open();
        report.setHeldOut(List.of(B));
        verifyXml(report, "pass", special);
        report.setHeldOut(List.of());
        verifyXml(report, "fail", special);
        entry(special, "Training", "5", A);
        verifyXml(open(), "fail", special);
    }

    private void verifyXml(DatasetReport report, String result, String special) throws Exception {
        Path output = temp.resolve(result + ".xml");
        DatasetReportXml.write(report, output);
        var schema = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                .newSchema(getClass().getResource("/schema/dataset-report.xsd"));
        schema.newValidator().validate(new StreamSource(output.toFile()));
        var root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(output.toFile()).getDocumentElement();
        OffsetDateTime.parse(root.getAttribute("created"));
        assertThat(root.getAttribute("result")).isEqualTo(result);
        assertThat(root.getAttribute("project")).isEqualTo("Demo");
        assertThat(root.getElementsByTagName("check").getLength()).isEqualTo(6);
        assertThat(root.getElementsByTagName("heldOut").getLength()).isEqualTo(report.heldOut().size());
        var datasets = root.getElementsByTagName("dataset");
        assertThat(datasets.getLength()).isEqualTo(report.rows().size());
        for (int i = 0; i < datasets.getLength(); i++) {
            var node = (Element) datasets.item(i);
            var row = report.rows().get(i);
            assertThat(node.getAttribute("name")).isEqualTo(row.name());
            assertThat(node.getAttribute("scenarios")).isEqualTo(String.valueOf(row.scenarios().size()));
            assertThat(node.getAttribute("static")).isEqualTo(String.valueOf(row.staticCount()));
            assertThat(node.getAttribute("dynamic")).isEqualTo(String.valueOf(row.dynamicCount()));
            assertThat(node.getAttribute("combinations")).isEqualTo(String.valueOf(row.combinations().size()));
            assertThat(node.getAttribute("sharedWithTraining")).isEqualTo(String.valueOf(row.shared().size()));
            assertThat(node.getAttribute("separatedBy")).isEqualTo(row.separatedBy());
            var scenarios = node.getElementsByTagName("scenario");
            assertThat(scenarios.getLength()).isEqualTo(row.scenarios().size());
            for (int j = 0; j < scenarios.getLength(); j++) {
                var item = (Element) scenarios.item(j);
                assertThat(item.getAttribute("name")).isEqualTo(row.scenarios().get(j).name());
            }
        }
        var test = (Element) datasets.item(1);
        assertThat(test.getAttribute("name")).isEqualTo(special);
        var first = (Element) test.getElementsByTagName("scenario").item(0);
        assertThat(first.getAttribute("name")).isEqualTo("Z");
        assertThat(first.hasAttribute("seed")).isFalse();
        assertThat(first.getAttribute("combination")).endsWith(special);
        var separation = (Element) root.getElementsByTagName("check").item(5);
        assertThat(separation.getElementsByTagName("scenario").getLength()).isEqualTo(result.equals("pass") ? 0 : 2);
    }

    @Test
    void preservesScenarioBytesAndUnknownSettingsAcrossReload() throws Exception {
        add("Train", "Training", "1", A, "x,1");
        Files.createFile(add("Test", "Test", "1", B).resolve("OutputBehaviourxml.xml"));
        Path settings = project.resolve("datasets.json");
        Files.writeString(settings, "{\"extra\":{\"value\":42},\"heldOut\":[]}");
        JSON.writeValue(project.resolve("scenarios.json").toFile(), catalog);
        var before = scenarioFiles();
        var report = DatasetReport.load(project, ScenarioCatalog.load(project));
        report.setHeldOut(List.of(A, B));
        report.setHeldOut(List.of(B));
        DatasetReportXml.write(report, temp.resolve("report.xml"));
        assertThatThrownBy(() -> DatasetReportXml.write(report, project.resolve("Test/OutputBehaviourxml.xml")))
                .isInstanceOf(java.io.IOException.class);
        assertThat(scenarioFiles()).isEqualTo(before);
        assertThat(JSON.readTree(settings.toFile()).at("/extra/value").asInt()).isEqualTo(42);
        assertThat(DatasetReport.load(project, ScenarioCatalog.load(project)).heldOut()).containsExactly(B);
    }

    private Map<Path, String> scenarioFiles() throws Exception {
        Map<Path, String> files = new TreeMap<>();
        try (var paths = Files.walk(project)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                if (!path.equals(project.resolve("datasets.json"))) {
                    files.put(path, Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
                }
            }
        }
        return files;
    }

    @Test
    void headerDistinguishesFailuresSkippedChecksAndMissingTraining() throws Exception {
        var report = open();
        assertThat(report.header()).isEqualTo("Pass \u00b7 2 checks not applicable \u00b7 No dataset named Training");
        add("T", "Training", "1", A);
        add("V", "Validation", "2", B);
        report = open();
        assertThat(report.header()).isEqualTo("Pass \u00b7 1 check not applicable");
        report.setHeldOut(List.of(A));
        assertThat(report.header()).isEqualTo("Fail \u00b7 1 check failed");
        add("Test", "Test", "1", "sky=Clear");
        report = open();
        assertThat(report.header()).isEqualTo("Fail \u00b7 2 checks failed");
        report.setHeldOut(List.of("sky=Clear"));
        assertThat(report.header()).isEqualTo("Pass");
    }
}
