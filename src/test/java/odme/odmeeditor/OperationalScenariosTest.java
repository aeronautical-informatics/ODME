package odme.odmeeditor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.common.collect.ArrayListMultimap;
import odme.controller.MenuController;
import odme.core.EditorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperationalScenariosTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    @TempDir Path project;

    private Path file() { return project.resolve("operational_scenarios.json"); }

    private ObjectNode add(OperationalScenarios data) {
        return data.add().put("name", "Cloud break-out").put("description", "A runway appears.");
    }

    @Test
    void roundTripsUtf8AndPreservesOrderedRows() throws Exception {
        var data = OperationalScenarios.load(project);
        assertThat(data.size()).isZero();
        assertThat(file()).doesNotExist();
        add(data);
        var scenario = add(data).put("description", "The aircraft starts in a low cloud layer in rain.\n"
                + "The runway appears below the cloud base. \"Überprüfung\"")
                .put("category", "Nominal").put("risk", "High").put("purpose", "Fast detection after break-out.")
                .put("status", "Draft").put("reviewedBy", "S. Example").put("reviewDate", "2026-12-26");
        var conditions = scenario.putArray("startConditions");
        conditions.addObject().put("condition", "Cloud base").put("value", "300–800 ft")
                .put("parameter", "Root/sky/skySpec/CloudBaseFt").put("basis", "Given");
        conditions.addObject().put("condition", "Rain");
        var events = scenario.putArray("events");
        events.addObject().put("trigger", "Height ≤ cloud base").put("event", "Aircraft leaves the cloud")
                .put("expectedOutput", "Runway by the 2nd image");
        events.addObject().put("event", "Descent");
        scenario.putObject("startOutsideOdd").put("intended", true).put("reason", "Starts below the cloud base (C3).");
        data.save(false);
        var saved = OperationalScenarios.load(project);
        assertThat(saved.get(1)).isEqualTo(scenario);
        assertThat(saved.get(1).path("id").asText()).isEqualTo("OS-2");
        assertThat(Files.readString(file())).contains("Überprüfung", "≤");
    }

    @Test
    void savesOnlyMandatoryFieldsWhenOthersAreEmpty() throws Exception {
        var data = OperationalScenarios.load(project);
        var scenario = add(data).put("purpose", " ").put("reviewDate", "");
        scenario.putArray("events");
        scenario.putObject("startOutsideOdd").put("intended", false);
        data.save(false);
        var reloaded = OperationalScenarios.load(project).get(0);
        assertThat(reloaded.size()).isEqualTo(3);
        assertThat(reloaded.has("id") && reloaded.has("name") && reloaded.has("description")).isTrue();
    }

    @Test
    void validationIdentifiesTheOffendingScenarioBeforeWriting() throws Exception {
        var data = OperationalScenarios.load(project);
        add(data);
        data.save(false);
        var before = Files.readAllBytes(file());
        var invalid = add(data);
        for (String key : List.of("name", "description", "id")) {
            String original = invalid.path(key).asText();
            invalid.remove(key);
            assertThatThrownBy(() -> data.save(false)).isInstanceOf(OperationalScenarios.InvalidScenario.class)
                    .hasMessageContaining(switch (key) {
                        case "id" -> "ID";
                        case "name" -> "Name";
                        default -> "Description";
                    });
            invalid.put(key, "  ");
            assertThatThrownBy(() -> data.save(false)).isInstanceOfSatisfying(
                    OperationalScenarios.InvalidScenario.class, ex -> {
                        assertThat(ex.index()).isEqualTo(1);
                        assertThat(ex.getMessage()).contains(key.equals("id") ? "Scenario 2" : "OS-2");
                    });
            invalid.put(key, original);
        }
        assertThat(Files.readAllBytes(file())).isEqualTo(before);
    }

    @Test
    void identifiersNeverGoBackwardsAndRepairMissingOrLowCounters() throws Exception {
        var data = OperationalScenarios.load(project);
        add(data);
        add(data);
        data.remove(1);
        data.save(false);
        var next = OperationalScenarios.load(project);
        assertThat(add(next).path("id").asText()).isEqualTo("OS-3");
        next.save(false);
        var root = (ObjectNode) JSON.readTree(file().toFile());
        root.remove("lastScenarioNumber");
        for (int i = 0; i < 2; i++) {
            JSON.writeValue(file().toFile(), root);
            assertThat(OperationalScenarios.load(project).add().path("id").asText()).isEqualTo("OS-4");
            root.put("lastScenarioNumber", 1);
        }
    }

    @Test
    void duplicateIsIndependentAndRequiresFreshReview() throws Exception {
        var data = OperationalScenarios.load(project);
        var original = add(data).put("status", "Approved").put("reviewedBy", "S. Example").put("reviewDate", "2026-12-26");
        original.putArray("events").addObject().put("event", "Cloud");
        var copy = data.duplicate(0);
        assertThat(copy.path("id").asText()).isEqualTo("OS-2");
        assertThat(copy.path("name").asText()).isEqualTo("Cloud break-out (copy)");
        assertThat(copy.has("status") || copy.has("reviewedBy") || copy.has("reviewDate")).isFalse();
        ((ObjectNode) copy.at("/events/0")).put("event", "Changed");
        assertThat(original.at("/events/0/event").asText()).isEqualTo("Cloud");
    }

    @Test
    void preservesUnknownFieldsDuringEditingAndReordering() throws Exception {
        Files.writeString(file(), """
                {"version":12,"operationalScenarios":[{"id":"OS-9","name":"N","description":"D",
                  "future":{"tags":[1,2]},"events":[{"event":"one","extra":3},{"event":"two"}]}]}
                """);
        var data = OperationalScenarios.load(project);
        data.get(0).put("name", "Changed");
        OperationalScenarios.move(data.get(0).withArray("events"), 0, 1);
        data.save(false);
        var tree = JSON.readTree(file().toFile());
        assertThat(tree.path("version").asInt()).isEqualTo(12);
        var first = OperationalScenarios.load(project).get(0);
        assertThat(first.at("/future/tags/1").asInt()).isEqualTo(2);
        assertThat(first.at("/events/1/extra").asInt()).isEqualTo(3);
    }

    @Test
    void rejectsCorruptionAndRepeatedIdsWithoutTouchingDisk() throws Exception {
        for (String raw : List.of("{broken", "{}", "{\"operationalScenarios\":{}}",
                "{\"operationalScenarios\":[{\"id\":\"OS-1\"},{\"id\":\"OS-1\"}]}",
                "{\"operationalScenarios\":[{\"events\":[42]}]}")) {
            Files.writeString(file(), raw);
            assertThatThrownBy(() -> OperationalScenarios.load(project)).isInstanceOf(IOException.class)
                    .hasMessageContaining("operational_scenarios.json");
            assertThat(Files.readString(file())).isEqualTo(raw);
        }
    }

    @Test
    void datesMustBeRealIsoDatesWhenPresent() throws Exception {
        var data = OperationalScenarios.load(project);
        var row = add(data);
        for (String date : List.of("", "2026-12-26")) {
            row.put("reviewDate", date);
            data.save(false);
        }
        for (String date : List.of("26.12.2026", "2026-02-30", "2026-2-2")) {
            row.put("reviewDate", date);
            assertThatThrownBy(() -> data.save(false)).isInstanceOf(OperationalScenarios.InvalidScenario.class)
                    .hasMessageContaining("YYYY-MM-DD");
        }
    }

    @Test
    void offersSavedPathsOnceIncludingFixedValuesAndKeepsMissingReferences() throws Exception {
        Files.writeString(project.resolve("Demo.xml"), "<Root><sky><skySpec><Rain/><Clear/></skySpec></sky></Root>");
        var values = ArrayListMultimap.<TreePath, String>create();
        for (String option : List.of("Rain", "Clear")) {
            values.put(new TreePath(new String[]{"Root", "sky", "skySpec", option}), "CloudBaseFt,double,400,300,800");
        }
        values.put(new TreePath(new String[]{"Root"}), "Fixed,int,4,4,4");
        try (var out = new ObjectOutputStream(Files.newOutputStream(project.resolve("Demo.ssdvar")))) {
            out.writeObject(values);
        }
        var parameters = OperationalParameters.load(project, "Demo");
        assertThat(parameters.paths()).containsExactlyInAnyOrder("Root/sky/skySpec", "Root/sky/skySpec/CloudBaseFt", "Root/Fixed");
        assertThat(parameters.label("Root/sky/skySpec/CloudBaseFt")).isEqualTo("CloudBaseFt");
        assertThat(parameters.label("Root/Former")).contains("Former", "Not in the current model");
        Files.writeString(project.resolve("Demo.ssdvar"), "corrupt");
        assertThat(OperationalParameters.load(project, "Demo").paths()).isEmpty();
        var data = OperationalScenarios.load(project);
        add(data).putArray("startConditions").addObject().put("parameter", "Root/Former");
        data.save(false);
        assertThat(OperationalScenarios.load(project).get(0).at("/startConditions/0/parameter").asText())
                .isEqualTo("Root/Former");
    }

    @Test
    void failedReplacementAndExternalEditsPreserveBothVersions() throws Exception {
        var data = OperationalScenarios.load(project);
        add(data);
        data.save(false);
        var before = Files.readAllBytes(file());
        data.get(0).put("name", "Still editing");
        assertThatThrownBy(() -> data.save(false, (temp, target) -> {
            assertThat(Files.readString(temp)).contains("Still editing");
            throw new IOException("Replacement failed");
        })).isInstanceOf(IOException.class);
        assertThat(Files.readAllBytes(file())).isEqualTo(before);
        assertThat(data.get(0).path("name").asText()).isEqualTo("Still editing");
        assertThat(data.changedOnDisk()).isFalse();
        Files.writeString(file(), "{\"operationalScenarios\":[]}");
        assertThat(data.changedOnDisk()).isTrue();
        assertThatThrownBy(() -> data.save(false)).isInstanceOf(OperationalScenarios.Conflict.class);
        assertThat(OperationalScenarios.load(project).size()).isZero();
        data.save(true);
        assertThat(data.changedOnDisk()).isFalse();
    }

    @Test
    void commitsTheActiveCellAndKeepsUnknownParameterPaths() throws Exception {
        var data = OperationalScenarios.load(project);
        var row = add(data);
        row.putArray("startConditions").addObject().put("parameter", "Root/Retired");
        var parameters = OperationalParameters.load(project, "Unmodelled");
        SwingUtilities.invokeAndWait(() -> {
            var conditions = new OperationalScenarioRows(false, parameters, () -> {});
            conditions.bind(row);
            var layout = (BorderLayout) conditions.getLayout();
            var scroll = (JScrollPane) layout.getLayoutComponent(BorderLayout.CENTER);
            var table = (JTable) scroll.getViewport().getView();
            assertThat(table.editCellAt(0, 0)).isTrue();
            ((JTextField) table.getEditorComponent()).setText("Cloud base");
            conditions.commit();
            assertThat(table.editCellAt(0, 2)).isTrue();
            conditions.commit();
            conditions.bind(null);
        });
        data.save(false);
        var condition = OperationalScenarios.load(project).get(0).at("/startConditions/0");
        assertThat(condition.path("condition").asText()).isEqualTo("Cloud base");
        assertThat(condition.path("parameter").asText()).isEqualTo("Root/Retired");
    }

    @Test
    void menuPositionAndMissingProjectMessage() {
        var old = MenuBar.fileMenuItems;
        var context = EditorContext.getInstance();
        String name = context.getProjName();
        try {
            MenuBar.fileMenuItems = new ArrayList<>();
            var menu = new MenuBar(null).show();
            assertThat(menu.getMenu(1).getText()).isEqualTo("Operational Scenarios");
            assertThat(menu.getMenu(1).getItem(0).getText()).isEqualTo("Operational Scenario Editor");
            assertThat(menu.getMenu(2).getText()).isEqualTo("Domain Modelling");
            context.setProjName("");
            var messages = new ArrayList<String>();
            new MenuController(null, (text, type) -> messages.add(text)).executeMenuAction("Operational Scenario Editor");
            assertThat(messages).containsExactly("Open or save a project first.");
        } finally {
            context.setProjName(name);
            MenuBar.fileMenuItems = old;
        }
    }
}
