package odme.odmeeditor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import javax.swing.JCheckBox;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.BorderLayout;
import java.awt.Point;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperationalRequirementsTest {
    @TempDir Path project;
    private static final ObjectMapper JSON = new ObjectMapper();
    private Path file() { return project.resolve(OperationalScenarios.FILE); }

    private OperationalScenarios model() throws IOException {
        var data = OperationalScenarios.load(project);
        data.add().put("name", "Cloud").put("description", "Break-out");
        data.add().put("name", "Rain").put("description", "Low visibility");
        data.addRequirement().put("text", "The function shall report visibility.");
        return data;
    }

    @Test
    void roundTripsRequirementFieldsAndOrderedLinksInUtf8() throws Exception {
        var data = model();
        data.add().put("name", "Sun").put("description", "Glare");
        var req = data.addRequirement().put("name", "Report \"not visible\"")
                .put("text", "The function shall report \"not visible\" while the runway cannot be seen.")
                .put("type", "Functional").put("verification", "Test")
                .put("criterion", "Detected at the latest in the 2nd image.\nÜberprüfung ≤ 2")
                .put("rationale", "The crew must know when the cross-check is not available.")
                .put("status", "Draft").put("reviewedBy", "S. Example").put("reviewDate", "2026-12-26");
        data.setLinked(1, "OS-2", true);
        data.setLinked(1, "OS-3", true);
        data.save(false);
        var loaded = OperationalScenarios.load(project);
        assertThat(loaded.requirement(1)).isEqualTo(req);
        assertThat(loaded.scenarioIds(1)).containsExactly("OS-2", "OS-3");
        assertThat(JSON.readTree(file().toFile()).path("lastRequirementNumber").asInt()).isEqualTo(2);
        assertThat(Files.readString(file())).contains("Überprüfung ≤ 2");
    }

    @Test
    void opensOs1FilesWithoutAddingScenarioFields() throws Exception {
        Files.writeString(file(), """
                {"lastScenarioNumber":3,"operationalScenarios":[
                  {"id":"OS-2","name":"Rain","description":"Low visibility","later":42}]}
                """);
        var before = JSON.readTree(file().toFile());
        var data = OperationalScenarios.load(project);
        assertThat(data.requirementCount()).isZero();
        data.save(false);
        assertThat(JSON.readTree(file().toFile()).get("operationalScenarios")).isEqualTo(before.get("operationalScenarios"));
    }

    @Test
    void requiresTextAndRealDatesButShallIsOnlyAHint() throws Exception {
        var data = model();
        data.save(false);
        byte[] before = Files.readAllBytes(file());
        var req = data.addRequirement();
        for (String value : List.of("", " \n ")) {
            if (!value.isEmpty()) req.put("text", value);
            assertThatThrownBy(() -> data.save(false)).isInstanceOfSatisfying(
                    OperationalScenarios.InvalidRequirement.class, ex -> {
                        assertThat(ex.index()).isEqualTo(1);
                        assertThat(ex.getMessage()).contains("R2", "text");
                    });
        }
        assertThat(Files.readAllBytes(file())).isEqualTo(before);
        assertThat(OperationalScenarios.hasShall("SHALL detect")).isTrue();
        assertThat(OperationalScenarios.hasShall("shallow")).isFalse();
        req.put("text", "Detect the runway").put("reviewDate", "2026-02-30");
        assertThatThrownBy(() -> data.save(false)).hasMessageContaining("YYYY-MM-DD");
        req.put("reviewDate", "").put("name", " ");
        data.save(false);
        assertThat(OperationalScenarios.load(project).requirement(1).size()).isEqualTo(2);
    }

    @Test
    void recoversCountersNeverReusesIdsAndRejectsDuplicateOrDamagedRequirements() throws Exception {
        var data = model();
        data.addRequirement();
        data.removeRequirement(1);
        data.save(false);
        assertThat(OperationalScenarios.load(project).addRequirement().path("id").asText()).isEqualTo("R3");
        var root = (ObjectNode) JSON.readTree(file().toFile());
        root.remove("lastRequirementNumber");
        root.withArray("requirements").addObject().put("id", "R7").put("text", "Test");
        JSON.writeValue(file().toFile(), root);
        assertThat(OperationalScenarios.load(project).addRequirement().path("id").asText()).isEqualTo("R8");
        root.put("lastRequirementNumber", 2);
        JSON.writeValue(file().toFile(), root);
        assertThat(OperationalScenarios.load(project).addRequirement().path("id").asText()).isEqualTo("R8");
        root.withArray("requirements").addObject().put("id", "R7");
        JSON.writeValue(file().toFile(), root);
        byte[] before = Files.readAllBytes(file());
        assertThatThrownBy(() -> OperationalScenarios.load(project)).isInstanceOf(IOException.class)
                .hasMessageContaining(OperationalScenarios.FILE).hasMessageContaining("R7");
        assertThat(Files.readAllBytes(file())).isEqualTo(before);
        root.put("requirements", "broken");
        JSON.writeValue(file().toFile(), root);
        assertThatThrownBy(() -> OperationalScenarios.load(project)).hasMessageContaining(OperationalScenarios.FILE);
    }

    @Test
    void editsFromEitherSideUseOnlyRequirementOwnedLinks() throws Exception {
        var data = model();
        var changes = new ArrayList<String>();
        SwingUtilities.invokeAndWait(() -> {
            var fromScenario = new OperationalLinks(data, () -> changes.add("scenario"));
            var fromRequirement = new OperationalLinks(data, () -> changes.add("requirement"));
            fromScenario.showRequirements("OS-1");
            ((JCheckBox) fromScenario.getComponent(0)).doClick(0);
            fromRequirement.showScenarios(0);
            var first = (JCheckBox) fromRequirement.getComponent(0);
            assertThat(first.getText()).contains("OS-1", "Cloud");
            assertThat(first.isSelected()).isTrue();
            first.doClick(0);
            fromScenario.showRequirements("OS-1");
            assertThat(((JCheckBox) fromScenario.getComponent(0)).isSelected()).isFalse();
        });
        assertThat(changes).containsExactly("scenario", "requirement");
        data.setLinked(0, "OS-1", true);
        data.setLinked(0, "OS-1", true);
        assertThat(data.requirementIds("OS-1")).containsExactly("R1");
        assertThat(data.scenarioIds(0)).containsExactly("OS-1");
        data.save(false);
        var loaded = OperationalScenarios.load(project);
        assertThat(loaded.get(0).has("requirements")).isFalse();
        loaded.setLinked(0, "OS-1", false);
        assertThat(loaded.requirementIds("OS-1")).isEmpty();
        loaded.save(false);
        assertThat(OperationalScenarios.load(project).requirement(0).has("scenarios")).isFalse();
    }

    @Test
    void deletingEitherEndRemovesOnlyItsLinks() throws Exception {
        var data = model();
        data.addRequirement().put("text", "Second");
        for (int i = 0; i < 2; i++) {
            data.setLinked(i, "OS-1", true);
            data.setLinked(i, "OS-2", true);
        }
        data.remove(0);
        assertThat(data.scenarioIds(0)).containsExactly("OS-2");
        assertThat(data.scenarioIds(1)).containsExactly("OS-2");
        data.removeRequirement(0);
        data.save(false);
        var saved = OperationalScenarios.load(project);
        assertThat(saved.size()).isOne();
        assertThat(saved.requirementIds("OS-2")).containsExactly("R2");
        assertThat(saved.requirement(0).path("text").asText()).isEqualTo("Second");
    }

    @Test
    void duplicatesHaveNoReviewOrLinks() throws Exception {
        var data = model();
        for (var item : List.of(data.get(0), data.requirement(0))) {
            item.put("status", "Approved").put("reviewedBy", "Reviewer").put("reviewDate", "2026-12-26");
        }
        data.setLinked(0, "OS-1", true);
        var scenario = data.duplicate(0);
        var req = data.duplicateRequirement(0);
        for (var copy : List.of(scenario, req)) {
            assertThat(copy.has("status") || copy.has("reviewedBy") || copy.has("reviewDate")).isFalse();
        }
        assertThat(data.scenarioIds(1)).isEmpty();
        assertThat(data.requirementIds(scenario.path("id").asText())).isEmpty();
        assertThat(data.requirementIds("OS-1")).containsExactly("R1");
        assertThat(req.path("id").asText()).isEqualTo("R2");
        assertThat(req.get("text")).isEqualTo(data.requirement(0).get("text"));
    }

    @Test
    void missingScenarioIdsSurviveAndCanBeRemoved() throws Exception {
        var data = model();
        data.setLinked(0, "OS-9", true);
        data.save(false);
        var saved = OperationalScenarios.load(project);
        assertThat(saved.scenarioIds(0)).containsExactly("OS-9");
        assertThat(saved.scenarioLabel("OS-9")).isEqualTo("OS-9 (not found)");
        SwingUtilities.invokeAndWait(() -> {
            var links = new OperationalLinks(saved, () -> {});
            links.showScenarios(0);
            var missing = (JCheckBox) links.getComponent(2);
            assertThat(missing.getText()).isEqualTo("OS-9 (not found)");
            assertThat(missing.isSelected()).isTrue();
            missing.doClick(0);
        });
        saved.save(false);
        assertThat(OperationalScenarios.load(project).scenarioIds(0)).isEmpty();
        saved.setLinked(0, "OS-3", true);
        assertThat(saved.add().path("id").asText()).isEqualTo("OS-4");
    }

    @Test
    void preservesUnknownRequirementEntriesAndOs1ConflictDetection() throws Exception {
        var data = model();
        data.requirement(0).putObject("future").put("version", 5);
        data.save(false);
        var edit = OperationalScenarios.load(project);
        edit.requirement(0).put("name", "Renamed");
        edit.save(false);
        assertThat(OperationalScenarios.load(project).requirement(0).at("/future/version").asInt()).isEqualTo(5);
        assertThatThrownBy(() -> data.save(false)).isInstanceOf(OperationalScenarios.Conflict.class);
    }

    private List<String> children(Element element) {
        var result = new ArrayList<String>();
        for (var n = element.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element child) result.add(child.getTagName());
        }
        return result;
    }

    private Element first(Element parent, String tag) {
        return (Element) parent.getElementsByTagName(tag).item(0);
    }

    @Test
    void exportsOrderedElementsEscapesValuesAndReportsDanglingLinks() throws Exception {
        var data = model();
        String special = "≤ 2 < 3 & \"Überprüfung\"\nSecond line";
        var s = data.get(0).put("category", "Nominal").put("risk", "High").put("status", "Draft")
                .put("reviewedBy", "S. Example").put("reviewDate", "2026-12-26").put("purpose", special);
        s.putArray("startConditions").addObject().put("condition", "Cloud base").put("value", special)
                .put("parameter", "Root/sky/CloudBaseFt").put("basis", "Given");
        s.putObject("startOutsideOdd").put("intended", true).put("reason", "Reason");
        s.putArray("events").addObject().put("trigger", "Start").put("event", "Descend").put("expectedOutput", special);
        data.get(1).putObject("startOutsideOdd").put("intended", false).put("reason", "Hidden");
        data.requirement(0).put("name", "Visibility").put("text", special).put("type", "Functional")
                .put("verification", "Test").put("status", "Draft").put("criterion", special).put("rationale", "Why");
        data.setLinked(0, "OS-1", true);
        data.setLinked(0, "OS-9", true);
        var bytes = new ByteArrayOutputStream();
        var omitted = OperationalScenarioXml.write(data, special, bytes);
        assertThat(omitted).containsExactly("R1 → OS-9");
        var root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(bytes.toByteArray())).getDocumentElement();
        assertThat(root.getTagName()).isEqualTo("operationalScenarioModel");
        assertThat(root.getAttribute("project")).isEqualTo(special);
        assertThat(children(root)).containsExactly("operationalScenario", "operationalScenario", "requirement");
        var scenario = first(root, "operationalScenario");
        assertThat(children(scenario)).containsExactly("name", "description", "purpose", "startConditions",
                "startOutsideOdd", "events", "requirementRef");
        assertThat(scenario.getAttributes().getLength()).isEqualTo(6);
        assertThat(scenario.getAttribute("id")).isEqualTo("OS-1");
        assertThat(scenario.getAttribute("category")).isEqualTo("Nominal");
        assertThat(scenario.getAttribute("risk")).isEqualTo("High");
        assertThat(scenario.getAttribute("status")).isEqualTo("Draft");
        assertThat(scenario.getAttribute("reviewedBy")).isEqualTo("S. Example");
        assertThat(scenario.getAttribute("reviewDate")).isEqualTo("2026-12-26");
        assertThat(first(scenario, "condition").getAttribute("basis")).isEqualTo("Given");
        assertThat(first(scenario, "condition").getAttribute("parameter")).isEqualTo("Root/sky/CloudBaseFt");
        assertThat(first(scenario, "condition").getAttribute("name")).isEqualTo("Cloud base");
        assertThat(first(scenario, "condition").getAttribute("value")).isEqualTo(special);
        assertThat(first(scenario, "startOutsideOdd").getTextContent()).isEqualTo("Reason");
        var event = first(scenario, "event");
        assertThat(event.getAttribute("number")).isEqualTo("1");
        assertThat(children(event)).containsExactly("trigger", "action", "expectedOutput");
        assertThat(first(event, "action").getTextContent()).isEqualTo("Descend");
        assertThat(first(event, "expectedOutput").getTextContent()).isEqualTo(special);
        assertThat(first(scenario, "requirementRef").getAttribute("id")).isEqualTo("R1");
        var other = (Element) root.getElementsByTagName("operationalScenario").item(1);
        assertThat(children(other)).containsExactly("name", "description");
        assertThat(other.getAttributes().getLength()).isOne();
        var req = first(root, "requirement");
        assertThat(children(req)).containsExactly("name", "text", "criterion", "rationale", "scenarioRef");
        assertThat(req.getAttributes().getLength()).isEqualTo(4);
        assertThat(req.getAttribute("id")).isEqualTo("R1");
        assertThat(req.getAttribute("type")).isEqualTo("Functional");
        assertThat(req.getAttribute("status")).isEqualTo("Draft");
        assertThat(req.getAttribute("verification")).isEqualTo("Test");
        assertThat(first(req, "text").getTextContent()).isEqualTo(special);
        assertThat(first(req, "scenarioRef").getAttribute("id")).isEqualTo("OS-1");
        assertThat(data.scenarioIds(0)).containsExactly("OS-1", "OS-9");
    }

    @Test
    void requirementTableWrapsAndRefreshesLinksWithoutMarkingTheProjectDirty() throws Exception {
        var data = model();
        data.requirement(0).put("text", "The function shall report runway visibility. ".repeat(20));
        SwingUtilities.invokeAndWait(() -> {
            var panel = new OperationalRequirementsPanel(data, () -> {
                throw new AssertionError("Selecting or refreshing a requirement must not edit it");
            });
            var split = (JSplitPane) panel.getComponent(0);
            var top = (javax.swing.JPanel) split.getTopComponent();
            var scroll = (JScrollPane) ((BorderLayout) top.getLayout()).getLayoutComponent(BorderLayout.CENTER);
            var table = (JTable) scroll.getViewport().getView();
            table.setSize(900, 200);
            table.doLayout();
            assertThat(table.getRowHeight(0)).isGreaterThan(table.getRowHeight());
            data.setLinked(0, "OS-1", true);
            panel.refreshLinks();
            assertThat(table.getValueAt(0, 2)).isEqualTo("OS-1");
            assertThat(table.getSelectedRow()).isZero();
        });
    }

    @Test
    void switchingScenariosResetsBothTablesAndHeightCapsAtTenRows() throws Exception {
        var data = model();
        var parameters = OperationalParameters.load(project, "Demo");
        SwingUtilities.invokeAndWait(() -> {
            for (boolean events : List.of(false, true)) {
                String field = events ? "events" : "startConditions";
                var rows = new OperationalScenarioRows(events, parameters, () -> {});
                for (int i = 0; i < 14; i++) data.get(0).withArray(field).addObject();
                for (int i = 0; i < 7; i++) data.get(1).withArray(field).addObject();
                var scroll = (JScrollPane) ((BorderLayout) rows.getLayout()).getLayoutComponent(BorderLayout.CENTER);
                var table = (JTable) scroll.getViewport().getView();
                rows.bind(data.get(0));
                assertThat(table.getPreferredScrollableViewportSize().height).isEqualTo(10 * table.getRowHeight());
                scroll.getViewport().setViewPosition(new Point(0, 40));
                rows.bind(data.get(1));
                assertThat(table.getPreferredScrollableViewportSize().height).isEqualTo(7 * table.getRowHeight());
                assertThat(scroll.getViewport().getViewPosition().y).isZero();
            }
        });
    }
}
