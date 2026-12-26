package odme.odmeeditor;

import behaviourtreetograph.BehaviourXmlWorkflow;
import com.google.common.collect.ArrayListMultimap;
import odme.odmeeditor.StructuralCoverageSupport.CoverageContext;
import odme.odmeeditor.StructuralCoverageSupport.ScenarioReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.tree.TreePath;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class TraceabilityTest {
    @TempDir Path project;
    private OperationalScenarios data;
    private ScenarioCatalog catalog;

    @BeforeEach
    void prepare() throws Exception {
        data = OperationalScenarios.load(project);
        catalog = ScenarioCatalog.load(project);
        Files.writeString(project.resolve("Demo.xml"), "<Root/>");
        variables(project, "x,double,5,0,10");
    }

    private void variables(Path directory, String value) throws Exception {
        var map = ArrayListMultimap.<TreePath, String>create();
        map.put(new TreePath("Root"), value);
        try (var out = new ObjectOutputStream(Files.newOutputStream(directory.resolve("Demo.ssdvar")))) {
            out.writeObject(map);
        }
    }

    private void pair(String tree) {
        var scenario = data.add().put("name", tree).put("description", "Approach").put("behaviorTree", tree);
        data.addRequirement().put("name", "Visibility").put("text", "Shall detect.");
        data.setLinked(data.requirementCount() - 1, scenario.path("id").asText(), true);
    }

    private Path dynamic(String name, String tree, String dataset, int value) throws Exception {
        catalog.append(name, "", "", null);
        var items = catalog.scenarios();
        items.get(items.size() - 1).assign(dataset);
        var folder = Files.createDirectory(project.resolve(name));
        variables(folder, "x,double," + value);
        Files.writeString(folder.resolve("OutputBehaviourxml.xml"),
                "<root><BehaviourTree ID=\"" + tree + "\"/></root>");
        Files.writeString(folder.resolve("xmlforxsd.xml"), "<entity name=\"Root\"/>");
        return folder;
    }

    private void merge(Path folder) throws Exception {
        BehaviourXmlWorkflow.mergeIntoScenario(folder.resolve("xmlforxsd.xml"),
                folder.resolve("OutputBehaviourxml.xml"), folder.resolve("MergedXMLforxsd.xml"));
    }

    private TraceMatrix matrix() throws Exception {
        return TraceMatrix.build(data, DynamicScenarios.scan(project));
    }

    private TraceChecks checks() {
        return TraceChecks.run(project, "Demo", data);
    }

    @Test
    void matrixShowsEveryCellInReportOrderAndCountsSharedRequirements() throws Exception {
        pair("Cloud");
        pair("Rain");
        data.add().put("name", "Other");
        data.addRequirement().put("text", "Third");
        data.setLinked(0, "OS-2", true);
        data.setLinked(2, "OS-3", true);
        dynamic("A", "Cloud", "Test-B", 5);
        dynamic("B", "Cloud", "training", 6);
        dynamic("C", "Cloud", "Training", 7);
        dynamic("D", "Rain", "Test-B", 8);
        catalog.save();
        var table = matrix();
        assertThat(table.headers()).containsExactly("Operational scenario", "R1", "R2", "R3",
                "Behavior tree", "Training", "Test-B");
        assertThat(table.tips().get(1)).contains("Visibility", "Shall detect.");
        assertThat(table.rows()).containsExactly(
                List.of("OS-1 — Cloud", "✓", "", "", "Cloud", "2", "1"),
                List.of("OS-2 — Rain", "✓", "✓", "", "Rain", "0", "1"),
                List.of("OS-3 — Other", "", "", "✓", "No behavior tree", "0", "0"),
                List.of("Total", "2", "1", "1", "", "2", "2"));
        dynamic("E", "Rain", "", 4);
        dynamic("F", "Rain", "Z", 5);
        catalog.save();
        assertThat(matrix().headers()).endsWith("Z", "Unassigned");
    }

    @Test
    void wideMatrixKeepsScenarioColumnVisibleAndReadOnly() throws Exception {
        pair("Cloud");
        for (int i = 0; i < 30; i++) data.addRequirement().put("text", "Long statement");
        var view = matrix();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            var scroll = TracePanels.matrixTable(view);
            var fixed = (javax.swing.JTable) scroll.getRowHeader().getView();
            var body = (javax.swing.JTable) scroll.getViewport().getView();
            assertThat(fixed.getColumnCount()).isOne();
            assertThat(fixed.getValueAt(0, 0)).isEqualTo("OS-1 — Cloud");
            assertThat(body.getAutoResizeMode()).isEqualTo(javax.swing.JTable.AUTO_RESIZE_OFF);
            assertThat(body.getColumnName(0)).isEqualTo("R1");
            assertThat(body.getValueAt(0, 0)).isEqualTo("✓");
            assertThat(body.isCellEditable(0, 0)).isFalse();
            assertThat(fixed.isCellEditable(0, 0)).isFalse();
            var header = body.getTableHeader().getDefaultRenderer();
            var cell = (javax.swing.JComponent) header.getTableCellRendererComponent(body, "R1", false, false, -1, 0);
            assertThat(cell.getToolTipText()).contains("Visibility", "Shall detect.");
        });
    }

    @Test
    void matrixHighlightsMissingLinksIncludingDanglingReferences() throws Exception {
        pair("Retired");
        data.setLinked(0, "OS-1", false);
        data.setLinked(0, "OS-9", true);
        data.add();
        var table = matrix();
        assertThat(table.gap(0, 0)).isTrue();
        assertThat(table.gap(-1, 1)).isTrue();
        assertThat(table.gap(2, 1)).isTrue();
        assertThat(table.gap(0, 2)).isTrue();
        assertThat(table.gap(1, 2)).isTrue();
        assertThat(table.rows().get(0).get(2)).isEqualTo("Retired (not found)");
        assertThat(table.rows().get(1).get(2)).isEqualTo("No behavior tree");
    }

    @Test
    void unsavedLinksAreVisibleButEarlierSnapshotsRemainIsolated() throws Exception {
        pair("B");
        data.save(false);
        var before = data.snapshot();
        data.setLinked(0, "OS-1", false);
        assertThat(matrix().rows().get(0).get(1)).isEmpty();
        assertThat(checks().check(1).result()).isEqualTo("0 of 1");
        assertThat(checks().check(2).result()).isEqualTo("0 of 1");
        assertThat(before.scenarioIds(0)).containsExactly("OS-1");
    }

    @Test
    void localChecksShowEmptyCompleteAndIncompleteStates() {
        for (var check : checks().rows()) {
            assertThat(check.result()).isEqualTo("–");
            assertThat(check.complete()).isFalse();
        }
        pair("B");
        for (var item : List.of(data.get(0), data.requirement(0))) {
            item.put("reviewedBy", "Ute").put("reviewDate", "2026-12-26");
        }
        var full = checks();
        for (int i : List.of(1, 2, 3, 7)) assertThat(full.check(i).complete()).isTrue();
        data.add().put("reviewedBy", "Ute");
        data.addRequirement().put("reviewedBy", "Ute").put("reviewDate", "2026-12-26");
        var partial = checks();
        for (int i : List.of(1, 2, 3)) assertThat(partial.check(i).result()).isEqualTo("1 of 2");
        assertThat(partial.check(7).result()).isEqualTo("3 of 4");
        assertThat(partial.check(7).open()).hasSize(1);
    }

    @Test
    void linksCountEvenWithoutRequirementsButMissingAndStaleFilesKeepCheckOpen() throws Exception {
        pair("B");
        data.setLinked(0, "OS-1", false);
        data.save(false);
        var folder = dynamic("Cloud", "B", "Test-B", 5);
        catalog.save();
        var missing = checks().check(4);
        assertThat(missing.result()).isEqualTo("1 of 1");
        assertThat(missing.note()).contains("1 Test-B", "Update scenario files…");
        assertThat(missing.complete()).isFalse();
        merge(folder);
        assertThat(checks().check(4).complete()).isTrue();
        data.get(0).put("description", "Changed");
        assertThat(checks().check(4).open().get(0).reason()).contains("out of date");
        dynamic("Other", "Unknown", "", 4);
        catalog.save();
        var mixed = checks().check(4);
        assertThat(mixed.result()).isEqualTo("1 of 2");
        assertThat(mixed.open()).hasSize(2);
    }

    @Test
    void insideCheckNamesIntendedUnmarkedAndUnreadableStartsAndIncludesLimits() throws Exception {
        pair("B");
        data.get(0).putObject("startOutsideOdd").put("intended", true).put("reason", "Fog");
        dynamic("Inside", "B", "", 5);
        dynamic("Limit", "B", "", 10);
        dynamic("Intended", "B", "", 11);
        dynamic("Unmarked", "Other", "", -1);
        Files.delete(dynamic("Broken", "B", "", 2).resolve("Demo.ssdvar"));
        catalog.save();
        var row = checks().check(5);
        assertThat(row.result()).isEqualTo("2 of 5");
        assertThat(row.note()).contains("1 start outside, marked as intended", "1 start outside, not marked");
        assertThat(row.open()).extracting(TraceChecks.Case::name)
                .containsExactlyInAnyOrder("Intended", "Unmarked", "Broken");
        assertThat(row.open().toString()).contains("Fog", "could not be read");
    }

    @Test
    void startRuleMatchesPairwiseCoverage() throws Exception {
        var refs = new ArrayList<ScenarioReference>();
        for (int x : List.of(-1, 0, 1, 10, 11)) {
            dynamic("S" + x, "B", "", x);
            refs.add(new ScenarioReference("S" + x, Set.of()));
        }
        catalog.save();
        var result = PairwiseProject.calculate(new CoverageContext("Demo", project, List.of(), List.of(), refs), 10);
        assertThat(result.outside()).isEqualTo(2);
        assertThat(checks().check(5).open()).hasSize(result.outside());
    }

    @Test
    void staticsUseLegacyRemarksAndSkipInitialAndDynamicScenarios() throws Exception {
        catalog.append("InitScenario", "", "", null);
        catalog.append("Legacy", "specialization combination: sky=Day Variable sample 5", "", 101L);
        catalog.append("MissingSeed", "", "sky=Day", null);
        catalog.append("MissingCombination", "", "", 202L);
        dynamic("Dynamic", "B", "", 3);
        catalog.save();
        var row = checks().check(6);
        assertThat(row.result()).isEqualTo("1 of 3");
        assertThat(row.note()).isEqualTo("Seeds 101, 202");
        assertThat(row.open()).extracting(TraceChecks.Case::name).containsExactly("MissingSeed", "MissingCombination");
    }

    @Test
    void openCasesCombineMultipleReasonsAndKeepLocalChecksOnCatalogError() throws Exception {
        pair("B");
        dynamic("Unlinked", "Other", "", 3);
        catalog.append("Static", "", "", null);
        catalog.save();
        var report = checks();
        assertThat(report.check(4).open()).hasSize(1);
        assertThat(report.check(4).open().get(0).reason()).contains("Other", "missing");
        assertThat(report.check(6).open()).hasSize(1);
        assertThat(report.check(6).open().get(0).reason()).contains("combination", "seed");
        Files.writeString(project.resolve("scenarios.json"), "[broken");
        var partial = checks();
        assertThat(partial.error()).contains("scenarios.json");
        for (int i : List.of(1, 2, 3, 7)) assertThat(partial.check(i)).isEqualTo(report.check(i));
    }

    @Test
    void csvQuotesAllFieldsAndProtectsSpreadsheetFormulas() throws Exception {
        pair("B");
        String name = "Über; \"Wolken\", tief\nzweite Zeile";
        data.get(0).put("name", name);
        for (String prefix : List.of("=", "+", "-", "@")) data.add().put("behaviorTree", prefix + "SUM(A1)");
        var csv = TraceExports.csv(matrix());
        assertThat(csv).startsWith("\uFEFF").contains("\"x\"").doesNotContain("✓");
        // Read a quoted field including embedded quotes and line breaks.
        var field = java.util.regex.Pattern.compile("\"((?:[^\"]|\"\")*)\"").matcher(csv);
        var cells = new ArrayList<String>();
        while (field.find()) cells.add(field.group(1).replace("\"\"", "\""));
        assertThat(cells).contains("OS-1 — " + name);
        for (String prefix : List.of("=", "+", "-", "@")) {
            assertThat(cells).anyMatch(value -> value.startsWith("'" + prefix + "SUM(A1)"));
        }
    }

    @Test
    void xmlRoundTripsAllChecksAndOpenCaseReasons() throws Exception {
        String name = "Über <Test> & \"A\"";
        data.add().put("name", name);
        var bytes = new ByteArrayOutputStream();
        var time = Instant.parse("2026-12-26T14:00:00Z");
        TraceExports.xml(checks(), name, time, bytes);
        var root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(bytes.toByteArray())).getDocumentElement();
        assertThat(root.getAttribute("project")).isEqualTo(name);
        assertThat(root.getAttribute("created")).isEqualTo(time.toString());
        var rows = root.getElementsByTagName("check");
        assertThat(rows.getLength()).isEqualTo(7);
        var row = (org.w3c.dom.Element) rows.item(0);
        assertThat(row.getAttribute("number")).isEqualTo("1");
        assertThat(row.getAttribute("result")).isEqualTo("0 of 1");
        assertThat(row.getAttribute("name")).contains("Operational scenarios");
        assertThat(row.hasAttribute("note")).isTrue();
        var item = (org.w3c.dom.Element) row.getElementsByTagName("openCase").item(0);
        assertThat(item.getAttribute("name")).contains(name);
        assertThat(item.getTextContent()).contains("requirement");
    }

    private Map<Path, String> files() throws Exception {
        var result = new TreeMap<Path, String>();
        try (var paths = Files.walk(project)) {
            for (var file : paths.filter(Files::isRegularFile).toList()) {
                result.put(file, Files.getLastModifiedTime(file) + ":" +
                        java.util.Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
            }
        }
        return result;
    }

    @Test
    void checksAndExportsAreReadOnlyAndLateResultsAreDiscarded() throws Exception {
        pair("B");
        data.save(false);
        var folder = dynamic("Cloud", "B", "Reference", 6);
        catalog.save();
        merge(folder);
        var before = files();
        assertThat(TraceExports.insideProject(project, folder.resolve("MergedXMLforxsd.xml"))).isTrue();
        assertThat(TraceExports.insideProject(project, project.resolve("new.csv"))).isTrue();
        assertThat(TraceExports.insideProject(project, project.resolve("../export.csv"))).isFalse();
        var refresh = new TraceRefresh();
        var shown = new ArrayList<String>();
        long first = refresh.begin();
        var older = checks();
        data.setLinked(0, "OS-1", false);
        long second = refresh.begin();
        var newer = checks();
        refresh.publish(second, () -> shown.add(newer.check(1).result()));
        refresh.publish(first, () -> shown.add(older.check(1).result()));
        assertThat(shown).containsExactly("0 of 1");
        TraceExports.csv(matrix());
        TraceExports.xml(newer, "Demo", Instant.now(), new ByteArrayOutputStream());
        assertThat(files()).isEqualTo(before);
    }

    @Test
    void syntheticRunwayDistribution() throws Exception {
        for (int i = 1; i <= 5; i++) pair("B" + i);
        for (int i = 2; i <= 4; i++) data.setLinked(0, "OS-" + i, true);
        data.setLinked(1, "OS-5", true);
        data.get(1).putObject("startOutsideOdd").put("intended", true);
        data.save(false);
        for (int i = 1; i <= 5; i++) {
            for (int j = 0; j < 9; j++) {
                merge(dynamic("B" + i + "_" + j, "B" + i, j == 8 ? "Reference" : "Test-B", i == 2 ? 11 : 5));
            }
        }
        for (int i = 0; i < 855; i++) catalog.append("S" + i, "", "sky=Day", (1 + i % 3) * 101L);
        catalog.save();
        var table = matrix();
        assertThat(table.rows().get(5)).containsExactly("Total", "4", "2", "1", "1", "1", "", "5", "40");
        long start = System.nanoTime();
        var report = checks();
        System.out.println("TM1 synthetic 900-scenario checks (ms): " + (System.nanoTime() - start) / 1_000_000);
        assertThat(report.error()).isEmpty();
        assertThat(report.rows()).extracting(TraceChecks.Check::result).containsExactly(
                "5 of 5", "5 of 5", "5 of 5", "45 of 45", "36 of 45", "855 of 855", "0 of 10");
        assertThat(report.check(4).complete()).isTrue();
        assertThat(report.check(4).note()).contains("40 Test-B, 5 Reference");
        assertThat(report.check(5).complete()).isFalse();
        assertThat(report.check(5).note()).contains("9 start outside, marked as intended");
        assertThat(report.check(6).note()).isEqualTo("Seeds 101, 202, 303");
    }

    @Test
    void replacementWithNoOtherUsersOmitsLossLine() throws Exception {
        pair("B");
        var folder = dynamic("Current", "B", "Test", 4);
        assertThat(data.mergeQuestion(folder, "Variant", 0)).contains("OS-1 — B is linked to B. Replace it with Variant?");
    }
}
