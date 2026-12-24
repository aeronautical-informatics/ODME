package odme.odmeeditor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static odme.odmeeditor.DatasetAssignment.Scope.*;
import static org.assertj.core.api.Assertions.assertThat;

class ScenarioCatalogTest {
    @TempDir Path project;
    private Path file;

    @BeforeEach
    void prepare() throws Exception {
        file = project.resolve("scenarios.json");
        Files.writeString(file, """
                [
                  {"scenario":{"name":"InitScenario","seed":"42","combination":"sky=Clear"}},
                  {"scenario":{"name":"Run_1","seed":"42","risk":"Low","remarks":"original","note":"x",
                               "combination":"sky=Clear; time=Day"},"extra":{"keep":true}},
                  {"scenario":{"name":"Run_2","seed":"420","dataset":"Custom","combination":"sky=Clearer"}},
                  {"scenario":{"name":"Old","remarks":"Automatically generated specialization combination: sky=Clear Variable sample 1 of 2"}}
                ]""");
        for (String name : Set.of("Run_2", "InitScenario")) {
            Files.createFile(Files.createDirectory(project.resolve(name)).resolve("OutputBehaviourxml.xml"));
        }
    }

    @Test
    void legacyCatalogRoundTripsWithoutMaterializingDisplayValues() throws Exception {
        String old = """
                [{"scenario":{"name":"Old","risk":"","remarks":"Automatically generated specialization combination: sky=Clear Variable sample 1 of 2"}}]""";
        Files.writeString(file, old);
        var catalog = ScenarioCatalog.load(project);
        var scenario = catalog.scenarios().get(0);
        assertThat(scenario.seed()).isEmpty();
        assertThat(scenario.dataset()).isEmpty();
        assertThat(scenario.combination()).isEqualTo("sky=Clear");
        assertThat(Files.readString(file)).isEqualTo(old);
        catalog.save();
        assertThat(json(Files.readString(file))).isEqualTo(json(old));
    }

    @Test
    void editAssignmentAndDeletionPreserveUnrelatedFieldsAndWrappers() throws Exception {
        ArrayNode expected = json(Files.readString(file));
        var catalog = ScenarioCatalog.load(project);
        catalog.edit("Run_1", "Low", "changed");
        catalog.save();
        catalog = ScenarioCatalog.load(project);
        DatasetAssignment.plan(catalog, SELECTED, "", Set.of("Run_1"), "Test-A").apply();
        catalog.delete(Set.of("Run_2"));
        catalog.save();
        ((ObjectNode) expected.get(1).get("scenario")).put("remarks", "changed").put("dataset", "Test-A");
        expected.remove(2);
        assertThat(json(Files.readString(file))).isEqualTo(expected);
    }

    @Test
    void allScopesExcludeInitAndMatchOnlyWholeElementsAndSeeds() throws Exception {
        var catalog = ScenarioCatalog.load(project);
        var selected = Set.of("InitScenario", "Run_2", "Old");
        assertThat(DatasetAssignment.elements(catalog)).containsExactlyInAnyOrder("sky=Clear", "time=Day", "sky=Clearer");
        assertThat(names(catalog, SELECTED, "", selected)).containsExactly("Run_2", "Old");
        assertThat(names(catalog, SEED, "42", selected)).containsExactly("Run_1");
        assertThat(names(catalog, PREFIX, "Run_", selected)).containsExactly("Run_1", "Run_2");
        assertThat(names(catalog, PREFIX, "Init", selected)).isEmpty();
        assertThat(names(catalog, ELEMENT, "sky=Clear", selected)).containsExactly("Run_1", "Old");
        assertThat(names(catalog, BEHAVIOR, "", selected)).containsExactly("Run_2");
        assertThat(names(catalog, PREFIX, "", selected)).isEmpty();
        assertThat(names(catalog, SEED, "", selected)).isEmpty();
    }

    @Test
    void oddAssignmentReplacesSeedAssignmentAndPreviewCountsOnlyChanges() throws Exception {
        var catalog = ScenarioCatalog.load(project);
        var first = DatasetAssignment.plan(catalog, SEED, "42", Set.of(), "Training");
        assertThat(first.overwrites()).isZero();
        first.apply();
        var next = DatasetAssignment.plan(catalog, ELEMENT, "sky=Clear", Set.of(), "Validation");
        assertThat(next.changes()).hasSize(2);
        assertThat(next.overwrites()).isOne();
        next.apply();
        catalog.save();
        catalog = ScenarioCatalog.load(project);
        assertThat(catalog.scenarios()).extracting(ScenarioCatalog.Scenario::dataset)
                .containsExactly("", "Validation", "Custom", "Validation");
        assertThat(DatasetAssignment.plan(catalog, ELEMENT, "sky=Clear", Set.of(), "Validation").changes()).isEmpty();
        var clear = DatasetAssignment.plan(catalog, SEED, "42", Set.of(), "");
        assertThat(clear.overwrites()).isOne();
        clear.apply();
        catalog.save();
        assertThat(ScenarioCatalog.load(project).scenarios().get(1).dataset()).isEmpty();
    }

    @Test
    void doubleClickUsesClickedScenarioAfterSortingAndMovingColumns() throws Exception {
        var scenarios = ScenarioCatalog.load(project).scenarios();
        SwingUtilities.invokeAndWait(() -> {
            class Manager extends ScenarioList {
                List<String> edited;

                @Override
                public void updateTableData(String name, String risk, String remarks) {
                    edited = List.of(name, risk, remarks);
                }
            }
            Manager manager = new Manager();
            var table = manager.createTable();
            manager.populateTable(scenarios);
            assertThat(table.getColumnModel().getColumnCount()).isEqualTo(6);
            table.getRowSorter().toggleSortOrder(table.getColumn("Name").getModelIndex());
            table.moveColumn(table.getColumnModel().getColumnIndex("Name"), 3);
            table.setSize(1000, 200);
            table.setRowSelectionInterval(0, 0);
            int y = table.getRowHeight() * 2 + 1; // InitScenario, Old, Run_1, Run_2
            table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0, 1, y, 2, false));
            assertThat(manager.edited).containsExactly("Run_1", "Low", "original");
        });
    }

    private List<String> names(ScenarioCatalog catalog, DatasetAssignment.Scope scope,
                                        String filter, Set<String> selected) {
        return DatasetAssignment.plan(catalog, scope, filter, selected, "Training")
                .changes().stream().map(ScenarioCatalog.Scenario::name).toList();
    }

    private ArrayNode json(String input) throws Exception {
        return (ArrayNode) new ObjectMapper().readTree(input);
    }
}
