package odme.odmeeditor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ArrayListMultimap;
import odme.odmeeditor.DatasetCoverage.Estimate;
import odme.odmeeditor.StructuralCoverageSupport.CoverageContext;
import odme.sampling.PairwiseCoverage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.tree.TreePath;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static odme.sampling.PairwiseCoverage.State.*;
import static org.assertj.core.api.Assertions.assertThat;

class DatasetCoverageTest {
    @TempDir Path project;
    private static final String HELD = "runwaySpec=C";
    private static final String RUNWAYS = "<runwaySpec><A> </A><B> </B><C> </C></runwaySpec>";
    private final ObjectMapper json = new ObjectMapper();
    private final List<Map<String, String>> catalog = new ArrayList<>();
    private final List<String> vars = new ArrayList<>(List.of("Root:x,double,1,0,10", "Root:y,double,1,0,10"));
    private String tree = RUNWAYS;

    private void save(Path path, List<String> entries) throws Exception {
        var map = ArrayListMultimap.<TreePath, String>create();
        for (String entry : entries) {
            var parts = entry.split(":", 2);
            map.put(new TreePath(parts[0].split("/")), parts[1]);
        }
        try (var out = new ObjectOutputStream(Files.newOutputStream(path))) {
            out.writeObject(map);
        }
    }

    private Path sample(String dataset, String choices, double x) throws Exception {
        String name = "S" + catalog.size();
        catalog.add(Map.of("name", name, "dataset", dataset, "combination", choices));
        Path folder = Files.createDirectory(project.resolve(name));
        save(folder.resolve("Demo.ssdvar"), List.of("Root:x,double," + x, "Root:y,double,1"));
        return folder;
    }

    private CoverageContext prepare(String... held) throws Exception {
        Files.writeString(project.resolve("Demo.xml"), "<Root>" + tree + "</Root>");
        save(project.resolve("Demo.ssdvar"), vars);
        json.writeValue(project.resolve("scenarios.json").toFile(), catalog.stream().map(s -> Map.of("scenario", s)).toList());
        json.writeValue(project.resolve("datasets.json").toFile(), Map.of("heldOut", held));
        var rows = catalog.stream().map(s -> new String[]{s.get("name"), "",
                "Automatically generated specialization combination: " + s.get("combination")}).toList();
        return StructuralCoverageSupport.loadCoverageContext("Demo", project, rows);
    }

    private List<Estimate> calculate(CoverageContext context) throws Exception {
        return DatasetCoverage.load(context).calculate(StructuralCoverageSupport.defaultSelectionRows(context), 10);
    }

    private Estimate named(List<Estimate> rows, String name) {
        return rows.stream().filter(r -> r.selection().name().equals(name)).findFirst().orElseThrow();
    }

    private PairwiseCoverage.Pair xy(Estimate row) {
        return row.pairs().all().pairs().stream().filter(p -> p.first().path().equals("Root/x")
                && p.second().path().equals("Root/y")).findFirst().orElseThrow();
    }

    @Test
    void widthsFollowFullPathsThroughReloadAndDatasetReports() throws Exception {
        vars.add("Root/runwaySpec/A:z,double,0,0,100");
        vars.add("Root/runwaySpec/C:z,double,1,0,10");
        sample("Training", "runwaySpec=A", 1);
        sample("Test", HELD, 2);
        var context = prepare(HELD);
        var widths = new BucketWidths(context);
        var defaults = StructuralCoverageSupport.defaultSelectionRows(context);
        assertThat(widths.rows()).isEqualTo(defaults);
        assertThat(StructuralCoverageSupport.analyze(context, widths.rows()))
                .isEqualTo(StructuralCoverageSupport.analyze(context, defaults));
        widths.save(widths.rows());
        var file = project.resolve("coverage.json");
        assertThat(file).doesNotExist();

        Files.writeString(file, "{\"extra\":42}");
        var key = new PairExclusions.Key("Root/x", "Root/y");
        PairExclusions.exclude(project, key, "Checked");
        var edited = defaults.stream().map(row -> {
            if (!row.variableName().equals("z")) return row;
            boolean first = row.pathDisplay().endsWith(" > A");
            return new StructuralCoverageSupport.ParameterSelectionRow(row.parameterId(), row.pathDisplay(),
                    row.variableName(), row.type(), row.min(), row.max(), first ? "10" : "5", first ? "" : "0-5;5-10");
        }).toList();
        widths.save(edited);
        var root = json.readTree(file.toFile());
        assertThat(root.path("extra").asInt()).isEqualTo(42);
        assertThat(root.path("bucketWidths").size()).isEqualTo(2);
        assertThat(root.path("bucketWidths").path("Root/runwaySpec/A/z").path("binSize").asText()).isEqualTo("10");
        assertThat(root.path("bucketWidths").path("Root/runwaySpec/C/z").path("customBins").asText()).isEqualTo("0-5;5-10");
        assertThat(PairExclusions.load(project).reasons()).containsEntry(key, "Checked");
        PairExclusions.exclude(project, new PairExclusions.Key("Root/x", "Root/runwaySpec"), "Also checked");
        assertThat(json.readTree(file.toFile()).path("bucketWidths")).isEqualTo(root.path("bucketWidths"));
        var reloaded = new BucketWidths(context);
        assertThat(reloaded.ignoredEntries()).isFalse();
        assertThat(reloaded.rows()).isEqualTo(edited);
        var estimates = DatasetCoverage.load(context).calculate(reloaded.rows(), 10);
        assertThat(named(estimates, "Training").report().totalParameterBins()).isEqualTo(20);
        assertThat(named(estimates, "Test").report().totalParameterBins()).isEqualTo(12);
        assertThat(estimates.get(0).report().totalParameterBins()).isEqualTo(22);
    }

    @Test
    void staleAndInvalidWidthsAreIgnoredAndPreserved() throws Exception {
        var context = prepare();
        var file = project.resolve("coverage.json");
        Files.writeString(file, """
                {"bucketWidths":{"Root/x":{"binSize":"NaN","customBins":""},
                                 "Gone/y":{"binSize":"10","customBins":""}}}
                """);
        var original = Files.readString(file);
        var widths = new BucketWidths(context);
        assertThat(widths.ignoredEntries()).isTrue();
        assertThat(widths.rows()).isEqualTo(StructuralCoverageSupport.defaultSelectionRows(context));
        widths.save(widths.rows());
        assertThat(Files.readString(file)).isEqualTo(original);
        var changes = widths.rows().stream().map(row ->
                new StructuralCoverageSupport.ParameterSelectionRow(row.parameterId(), row.pathDisplay(),
                        row.variableName(), row.type(), row.min(), row.max(), "1",
                        row.variableName().equals("x") ? "bad" : "")).toList();
        widths.save(changes);
        var saved = json.readTree(file.toFile()).path("bucketWidths");
        assertThat(saved.path("Root/x").path("binSize").asText()).isEqualTo("NaN");
        assertThat(saved.path("Gone/y").path("binSize").asText()).isEqualTo("10");
        assertThat(saved.path("Root/y").path("binSize").asText()).isEqualTo("1");
        Files.writeString(file, original);
        widths.save(changes);
        assertThat(Files.readString(file)).isEqualTo(original);
    }

    @Test
    void appliesHeldOutRulesUsingActualOptionsAndIgnoresUnreadableScenarios() throws Exception {
        sample("Training", "runwaySpec=A", 1);
        var manual = sample("Test", "", 1);
        Files.writeString(manual.resolve("Demo.xml"), "<Root><C/></Root>");
        catalog.add(Map.of("name", "Missing", "dataset", "Test", "combination", "runwaySpec=B"));
        sample("Mixed", "runwaySpec=B", 1);
        sample("Mixed", HELD, 2);
        var rows = calculate(prepare(HELD));
        assertThat(named(rows, "Training").selection().countedAgainst()).isEqualTo("Without " + HELD);
        assertThat(named(rows, "Test").selection().countedAgainst()).isEqualTo("Only " + HELD);
        assertThat(named(rows, "Test").pairs().all().unreadable()).isOne();
        assertThat(named(rows, "Mixed").selection().countedAgainst()).isEqualTo("Whole ODD");
        assertThat(calculate(prepare())).allSatisfy(row -> assertThat(row.selection().countedAgainst()).isEqualTo("Whole ODD"));
    }

    @Test
    void ordinaryMissingOptionsStayGapsAndOmittedBranchesLoseTheirParameters() throws Exception {
        vars.add("Root/runwaySpec/C:z,double,1,0,10");
        sample("Training", "runwaySpec=A", 1);
        var rows = calculate(prepare(HELD));
        var training = named(rows, "Training");
        assertThat(training.report().totalStructuralOptions()).isEqualTo(2);
        assertThat(training.report().coveredStructuralOptions()).isOne();
        assertThat(training.report().parameterResults()).hasSize(2);
        assertThat(rows.get(0).report().parameterResults()).hasSize(3);
        var pair = training.pairs().all().pairs().stream().filter(p -> p.first().path().endsWith("runwaySpec")
                && p.second().path().endsWith("/x")).findFirst().orElseThrow();
        assertThat(pair.first().buckets()).extracting(PairwiseCoverage.Bucket::label).containsExactly("A", "B");
        assertThat(pair.cell(1, 1).state()).isEqualTo(GAP);
    }

    @Test
    void singleOptionDisappearsButNumericEdgesComeFromTheWholeModel() throws Exception {
        vars.add("Root/runwaySpec/A:z,double,0,0,100");
        vars.add("Root/runwaySpec/C:z,double,1,0,10");
        var folder = sample("Test", HELD, 2);
        save(folder.resolve("Demo.ssdvar"), List.of("Root:x,double,2", "Root:y,double,1", "Root/C:z,double,1"));
        var rows = calculate(prepare(HELD));
        var test = named(rows, "Test").pairs().all();
        assertThat(test.pairs()).hasSize(3);
        assertThat(test.parameters()).containsExactlyElementsOf(rows.get(0).pairs().all().parameters().stream()
                .filter(p -> !p.type().equals("option")).toList());
        assertThat(test.outside()).isZero();
        assertThat(test.unreachable()).isPositive();
    }

    @Test
    void thinCellIsReachableForPeersEvenWhenOnlyAnotherSetHasAWitness() throws Exception {
        save(project.resolve("Demo.ssdcon"), List.of("Root:@x < 5 || @x == 5.123456789"));
        sample("Training", "runwaySpec=A", 1);
        sample("Validation", "runwaySpec=B", 2);
        assertThat(xy(named(calculate(prepare(HELD)), "Training")).cell(5, 1).state()).isEqualTo(UNREACHABLE);
        sample("Validation", "runwaySpec=B", 5.123456789);
        var rows = calculate(prepare(HELD));
        var train = xy(named(rows, "Training"));
        var validation = xy(named(rows, "Validation"));
        assertThat(train.cell(5, 1).state()).isEqualTo(GAP);
        assertThat(validation.cell(5, 1).state()).isEqualTo(COVERED);
        assertThat(train.cells()).extracting(c -> c.state() == UNREACHABLE)
                .isEqualTo(validation.cells().stream().map(c -> c.state() == UNREACHABLE).toList());
    }

    @Test
    void allScenariosMatchesTheOriginalCalculationsWithOrWithoutHoldouts() throws Exception {
        sample("Training", "runwaySpec=A", 2);
        sample("Test", HELD, 11);
        var context = prepare();
        var original = PairwiseProject.calculate(context, 10);
        var structural = StructuralCoverageSupport.analyze(context, StructuralCoverageSupport.defaultSelectionRows(context));
        for (var all : List.of(calculate(context).get(0), calculate(prepare(HELD)).get(0))) {
            assertThat(all.selection().name()).isEqualTo("All scenarios");
            assertThat(all.pairs().all()).isEqualTo(original);
            assertThat(all.report()).isEqualTo(structural);
        }
    }

    @Test
    void appliesTwoSpecializationsIndependentlyAndIgnoresObsoleteOptions() throws Exception {
        tree += "<skySpec><Day> </Day><Night> </Night></skySpec>";
        sample("Test", "runwaySpec=A; skySpec=Night", 2);
        var row = named(calculate(prepare(HELD, "skySpec=Night", "runwaySpec=Retired", "goneSpec=X")), "Test");
        assertThat(row.selection().countedAgainst()).contains("Without " + HELD, "Only skySpec=Night")
                .doesNotContain("Retired", "goneSpec");
        assertThat(row.report().totalStructuralOptions()).isEqualTo(3);
        assertThat(row.pairs().all().pairs()).hasSize(3);
    }

    @Test
    void projectExclusionsApplyOnlyWhereThePairExists() throws Exception {
        sample("Training", "runwaySpec=A", 2);
        sample("Test", HELD, 3);
        var context = prepare(HELD);
        var before = calculate(context);
        PairExclusions.exclude(project, new PairExclusions.Key("Root/runwaySpec", "Root/x"), "Reviewed");
        var after = calculate(context);
        for (String name : List.of("All scenarios", "Training")) {
            assertThat(named(after, name).pairs().counted().pairs()).hasSize(2);
        }
        var test = named(after, "Test").pairs();
        assertThat(test.counted()).isEqualTo(named(before, "Test").pairs().counted());
        assertThat(test.exclusions()).noneMatch(e -> e.status().equals("Not in the current model"));
    }

    @Test
    void followsDatasetReportNamesAndHandlesMissingAssignmentsAndBadSettings() throws Exception {
        sample("", HELD, 3);
        assertThat(DatasetCoverage.load(prepare()).selections()).hasSize(1);
        for (var name : List.of("Test-B", "training", "Test-A", "Validation")) sample(name, HELD, 2);
        var context = prepare();
        var report = DatasetReport.load(project, ScenarioCatalog.load(project));
        var names = DatasetCoverage.load(context).selections().stream().map(DatasetCoverage.Selection::name).toList();
        assertThat(names).containsExactly("All scenarios", "Training", "Validation", "Test-A", "Test-B", "Unassigned");
        assertThat(names.subList(1, names.size())).containsExactlyElementsOf(report.rows().stream().map(DatasetReport.Row::name).toList());
        Files.writeString(project.resolve("datasets.json"), "{\"heldOut\":42}");
        var fallback = DatasetCoverage.load(context);
        assertThat(fallback.error()).isEqualTo("Expected a heldOut array in datasets.json");
        assertThat(fallback.selections()).hasSize(1);
        assertThat(calculate(context).get(0).pairs().all().outside()).isZero();
    }

    private Map<String, String> snapshot() throws Exception {
        var result = new TreeMap<String, String>();
        try (var files = Files.walk(project)) {
            for (var path : files.filter(Files::isRegularFile).toList()) {
                result.put(path.toString(), Files.getLastModifiedTime(path) + ":" +
                        java.util.Base64.getEncoder().encodeToString(Files.readAllBytes(path)));
            }
        }
        return result;
    }

    @Test
    void comparisonTableDescribesAllSetsAndLeavesEveryFileUntouched() throws Exception {
        sample("Training", "runwaySpec=A", 2);
        sample("Test", HELD, 12);
        var context = prepare(HELD);
        var before = snapshot();
        var table = DatasetCoverage.table(calculate(context));
        assertThat(table.getRowCount()).isEqualTo(3);
        assertThat(table.getColumnCount()).isEqualTo(9);
        assertThat(table.getValueAt(0, 2)).isEqualTo("Whole ODD");
        assertThat(table.getValueAt(1, 0)).isEqualTo("Training");
        assertThat(table.getValueAt(1, 1)).isEqualTo(1);
        assertThat(table.getValueAt(1, 2)).isEqualTo("Without " + HELD);
        assertThat(table.getValueAt(1, 3)).isEqualTo("1 / 2");
        assertThat(table.getValueAt(1, 5)).isEqualTo(3);
        assertThat(table.getValueAt(2, 2)).isEqualTo("Only " + HELD);
        assertThat(table.getValueAt(2, 6)).isEqualTo(100);
        assertThat(table.getValueAt(2, 8)).isEqualTo(1);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void timesFullReportForSixSetsAndThreeDistinctDomains() throws Exception {
        var xml = new StringBuilder();
        int[] sizes = {5, 5, 3, 3};
        for (int i = 0; i < sizes.length; i++) {
            xml.append("<p").append(i).append("Spec>");
            for (int j = 0; j < sizes[i]; j++) xml.append("<O").append(j).append("> </O").append(j).append(">");
            xml.append("</p").append(i).append("Spec>");
        }
        tree = xml.toString();
        vars.clear();
        for (int j = 0; j < 10; j++) vars.add("Root:v" + j + ",double,0,0,10");
        save(project.resolve("Demo.ssdcon"), List.of("Root:if (@v0 >= 5) then (@v1 < 5) else true()",
                "Root:@v2 + @v3 <= 20", "Root:@v4 >= 0"));
        var names = List.of("Training", "Validation", "Test-ID", "Test-B", "Reference");
        for (int i = 0; i < 900; i++) {
            var choices = new ArrayList<String>();
            int index = i / 4;
            String name = index % 5 == 4 ? "Test-A" : names.get(i % 5);
            for (int j = 0; j < sizes.length; j++) {
                choices.add("p" + j + "Spec=O" + index % sizes[j]);
                index /= sizes[j];
            }
            var values = new ArrayList<String>();
            for (int j = 0; j < 10; j++) values.add("Root:v" + j + ",double," + ((i + j) % 5));
            String id = "S" + i;
            catalog.add(Map.of("name", id, "dataset", name, "combination", String.join("; ", choices)));
            save(Files.createDirectory(project.resolve(id)).resolve("Demo.ssdvar"), values);
        }
        var context = prepare("p0Spec=O4");
        long start = System.nanoTime();
        var rows = calculate(context);
        System.out.printf(java.util.Locale.US, "C2 all sets (900 scenarios, 225 combinations, 10 buckets): %.3f s%n",
                (System.nanoTime() - start) / 1e9);
        assertThat(rows).hasSize(7);
        assertThat(rows.get(0).pairs().all().pairs()).hasSize(91);
        assertThat(named(rows, "Test-A").pairs().all().pairs()).hasSize(78);
    }
}
