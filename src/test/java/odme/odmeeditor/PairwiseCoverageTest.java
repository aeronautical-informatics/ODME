package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import odme.odmeeditor.StructuralCoverageSupport.CoverageContext;
import odme.odmeeditor.StructuralCoverageSupport.ScenarioReference;
import odme.sampling.PairwiseCoverage.Pair;
import odme.sampling.PairwiseCoverage.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.tree.TreePath;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static odme.sampling.PairwiseCoverage.State.COVERED;
import static odme.sampling.PairwiseCoverage.State.GAP;
import static odme.sampling.PairwiseCoverage.State.UNREACHABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PairwiseCoverageTest {
    @TempDir Path project;
    private String tree = "<Root/>";
    private final List<String> vars = new ArrayList<>();
    private final List<String> constraints = new ArrayList<>();
    private final List<ScenarioReference> scenarios = new ArrayList<>();
    private final List<String> catalog = new ArrayList<>();

    private void save(Path file, List<String> entries) throws Exception {
        var map = ArrayListMultimap.<TreePath, String>create();
        for (String entry : entries) {
            String[] parts = entry.split(":", 2);
            map.put(new TreePath(parts[0].split("/")), parts[1]);
        }
        try (var out = new ObjectOutputStream(Files.newOutputStream(file))) {
            out.writeObject(map);
        }
    }

    private Path sample(String combination, String... values) throws Exception {
        String name = "S" + scenarios.size();
        var directory = Files.createDirectory(project.resolve(name));
        save(directory.resolve("Demo.ssdvar"), List.of(values));
        scenarios.add(new ScenarioReference(name, Set.of()));
        catalog.add("{\"scenario\":{\"name\":\"" + name + "\",\"combination\":\"" + combination + "\"}}");
        return directory;
    }

    private CoverageContext prepare() throws Exception {
        Files.writeString(project.resolve("Demo.xml"), tree);
        save(project.resolve("Demo.ssdvar"), vars);
        save(project.resolve("Demo.ssdcon"), constraints);
        Files.writeString(project.resolve("scenarios.json"), "[" + String.join(",", catalog) + "]");
        return new CoverageContext("Demo", project, List.of(), List.of(), scenarios);
    }

    private Result calculate() throws Exception {
        return PairwiseProject.calculate(prepare(), 10);
    }

    private void xy() {
        vars.add("Root:x,double,0,0,10");
        vars.add("Root:y,double,0,0,10");
    }

    private Pair pair(Result r, String x, String y) {
        return r.pairs().stream().filter(p -> p.first().path().endsWith("/" + x)
                && p.second().path().endsWith("/" + y)).findFirst().orElseThrow();
    }

    @Test
    void rejectsExactlyTheForbiddenQuadrant() throws Exception {
        xy();
        String rule = "if (@x >= 5) then (@y < 5) else true()";
        constraints.add("Root:" + rule);
        var r = calculate();
        assertThat(r.reachable()).isEqualTo(75);
        assertThat(r.unreachable()).isEqualTo(25);
        assertThat(r.pairs().get(0).cells()).filteredOn(c -> c.state() == UNREACHABLE)
                .allSatisfy(c -> assertThat(c.reason()).isEqualTo(rule));
    }

    @Test
    void findsTheThinFeasibleStrip() throws Exception {
        xy();
        constraints.add("Root:if (@y >= 5) then (@x >= 4.999) else true()");
        assertThat(pair(calculate(), "x", "y").cell(4, 5).state()).isEqualTo(GAP);
    }

    private void options() {
        tree = "<Root><ModeSpec><A/><B/></ModeSpec></Root>";
    }

    @Test
    void mergesOptionRangesAndIntersectsClosedEndpointsExactly() throws Exception {
        options();
        vars.add("Root/ModeSpec/A:x,double,1,0,5");
        vars.add("Root/ModeSpec/B:x,double,6,5,10");
        sample("ModeSpec=A", "Root/A:x,double,5");
        var r = calculate();
        assertThat(r.parameters()).hasSize(2);
        var p = pair(r, "ModeSpec", "x");
        assertThat(p.second().buckets()).hasSize(10);
        assertThat(p.cell(0, 5).state()).isEqualTo(COVERED);
        assertThat(p.unreachable()).isEqualTo(9);
        assertThat(p.cells()).filteredOn(c -> c.state() == UNREACHABLE)
                .allSatisfy(c -> assertThat(c.reason()).isEqualTo("Model structure"));
    }

    @Test
    void includesFixedValuesOnlyWhenAnotherOptionVaries() throws Exception {
        options();
        vars.add("Root/ModeSpec/A:x,double,1,1,1");
        vars.add("Root/ModeSpec/B:x,double,9,9,9");
        assertThat(calculate().parameters()).hasSize(1);
        vars.set(1, "Root/ModeSpec/B:x,double,9,8,11");
        var p = pair(calculate(), "ModeSpec", "x");
        assertThat(p.second().index(1)).isZero();
        assertThat(p.second().index(11)).isEqualTo(9);
        assertThat(p.reachable()).isEqualTo(4);
    }

    @Test
    void groupsOnlyWholeIntegersAndGivesBooleansTwoValues() throws Exception {
        for (int end : List.of(8, 99, 10)) vars.add("Root:n" + end + ",int,0,0," + end);
        vars.add("Root:flag,boolean,false");
        var r = calculate();
        assertThat(r.parameters()).extracting(p -> p.buckets().size()).containsExactlyInAnyOrder(9, 10, 6, 2);
        assertThat(r.parameters().stream().filter(p -> p.path().endsWith("/n10")).findFirst().orElseThrow()
                .buckets().get(5).label()).isEqualTo("10");
    }

    @Test
    void roundsRangeLabelsToTenSignificantDigitsWithoutMovingBoundaries() throws Exception {
        double low = -26.700000000000003;
        double high = 0.0001234567890678;
        vars.add("Root:x,double,0," + low + "," + high);
        var x = calculate().parameters().get(0);
        var first = x.buckets().get(0);
        var last = x.buckets().get(9);
        assertThat(first.label()).startsWith("[-26.7, ");
        assertThat(last.label()).endsWith(", 0.0001234567891]");
        assertThat(first.low()).isEqualTo(low);
        assertThat(last.high()).isEqualTo(high);
        double edge = low + (high - low) / 10;
        assertThat(first.high()).isEqualTo(Math.nextDown(edge));
        assertThat(x.index(Math.nextDown(edge))).isZero();
        assertThat(x.index(edge)).isOne();
    }

    @Test
    void assignsEachBoundaryOnceIncludingMaximum() throws Exception {
        xy();
        for (int i = 0; i <= 10; i++) sample("", "Root:x,double," + i, "Root:y,double," + i);
        var p = pair(calculate(), "x", "y");
        for (int i = 0; i < 10; i++) assertThat(p.cell(i, i).count()).isEqualTo(i == 9 ? 2 : 1);
        assertThat(p.covered()).isEqualTo(10);
    }

    @Test
    void handCountAndWeakestFirstTable() throws Exception {
        for (String name : List.of("a", "b", "c")) vars.add("Root:" + name + ",boolean,false");
        for (int i = 0; i < 4; i++) sample("", "Root:a,boolean," + (i >= 2),
                "Root:b,boolean," + (i >= 2), "Root:c,boolean," + (i % 2 == 1));
        var r = calculate();
        assertThat(r.covered()).isEqualTo(10);
        assertThat(r.gaps()).isEqualTo(2);
        assertThat(r.percent()).isCloseTo(1000.0 / 12, within(1e-8));
        assertThat(r.pairs()).extracting(Pair::covered).containsExactly(2, 4, 4);
        assertThat(r.pairs()).extracting(Pair::gaps).containsExactly(2, 0, 0);
        assertThat(r.pairs()).extracting(Pair::percent).containsExactly(50.0, 100.0, 100.0);
        var table = new PairwiseCoveragePanel.Pairs(r);
        assertThat(table.getValueAt(0, 3)).isEqualTo(2);
        assertThat(table.getValueAt(0, 5)).isEqualTo(50.0);
    }

    @Test
    void invalidScenariosContributeNothing() throws Exception {
        xy();
        constraints.add("Root:@x <= @y");
        sample("", "Root:x,double,4", "Root:y,double,3");
        sample("", "Root:x,double,4", "Root:y,double,11");
        sample("", "Root:x,double,1", "Root:y,double,2");
        var r = calculate();
        assertThat(r.outside()).isEqualTo(2);
        assertThat(r.covered()).isOne();
        assertThat(r.pairs().get(0).cell(1, 2).count()).isOne();
    }

    @Test
    void deterministicAcrossRunsAndScenarioOrder() throws Exception {
        xy();
        constraints.add("Root:@x >= 1");
        constraints.add("Root:@y >= 1");
        sample("", "Root:x,double,2", "Root:y,double,5");
        sample("", "Root:x,double,9", "Root:y,double,8");
        var first = calculate();
        assertThat(calculate()).isEqualTo(first);
        Collections.reverse(scenarios);
        assertThat(calculate()).isEqualTo(first);
    }

    @Test
    void preservesExistingPruningParameterAndOverallMetrics() throws Exception {
        options();
        vars.add("Root:count,double,1,0,10");
        for (int i = 1; i <= 2; i++) sample("ModeSpec=A", "Root:count,double," + i);
        prepare();
        var context = new CoverageContext("Demo", project, List.of(
                new StructuralCoverageSupport.ParameterDefinition("count", "Root", "count", "double", 0, 10, Set.of("Root"))),
                List.of("A", "B").stream().map(x -> new StructuralCoverageSupport.StructuralOption(
                        "ModeSpec=" + x, "ModeSpec", x, x, Set.of("Root>ModeSpec>" + x))).toList(),
                scenarios.stream().map(s -> new ScenarioReference(s.scenarioName(), Set.of("ModeSpec=A"))).toList());
        var settings = List.of(new StructuralCoverageSupport.ParameterSelectionRow(
                "count", "Root", "count", "double", 0, 10, "1", ""));
        var before = StructuralCoverageSupport.analyze(context, settings);
        assertThat(PairwiseProject.calculate(context, 10).covered()).isEqualTo(2);
        assertThat(StructuralCoverageSupport.analyze(context, settings)).isEqualTo(before);
        assertThat(before.structuralCoveragePercent()).isEqualTo(50);
        assertThat(before.parameterCoveragePercent()).isEqualTo(20);
        assertThat(before.overallCoveragePercent()).isEqualTo(35);
    }

    @Test
    void separatesSameNamedChoicesAndRespectsNestedPresenceAndPruning() throws Exception {
        tree = "<Root><Left><ModeSpec><A><SkySpec><Rain/><Sun/></SkySpec></A><B/></ModeSpec></Left>"
                + "<Right><ModeSpec><A/><B/></ModeSpec></Right></Root>";
        vars.add("Root/Left/ModeSpec/A:fixed,int,2,2,2");
        constraints.add("Root:@fixed > 0");
        sample("ModeSpec=A; SkySpec=Rain; ModeSpec=B", "Root/Left/A:fixed,int,2");
        var folder = sample("");
        Files.writeString(folder.resolve("Demo.xml"), "<Root><Left><B/></Left><Right><A/></Right></Root>");
        var r = calculate();
        assertThat(r.parameters()).hasSize(3);
        assertThat(r.outside()).isZero();
        assertThat(pair(r, "Left/ModeSpec", "Right/ModeSpec").covered()).isEqualTo(2);
        var nested = pair(r, "Left/ModeSpec", "SkySpec");
        assertThat(nested.covered()).isOne();
        assertThat(nested.unreachable()).isEqualTo(2);
    }

    @Test
    void mutuallyExclusiveParametersSortLastWithNoPercentage() throws Exception {
        options();
        vars.add("Root/ModeSpec/A:x,double,0,0,1");
        vars.add("Root/ModeSpec/B:y,double,0,0,1");
        var result = calculate();
        var last = result.pairs().get(2);
        assertThat(last.reachable()).isZero();
        assertThat(last.unreachable()).isEqualTo(100);
        assertThat(PairwiseCoveragePanel.percent(last.percent())).isEqualTo("-");
    }

    @Test
    void identifiesJointExclusionsWhenNoSingleRuleAlwaysFails() throws Exception {
        xy();
        constraints.add("Root:@x >= 2");
        constraints.add("Root:@x < 2");
        var result = PairwiseProject.calculate(prepare(), 2);
        assertThat(pair(result, "x", "y").cell(0, 0).reason()).isEqualTo("Combination of constraints");
        assertThat(pair(result, "x", "y").cell(1, 0).reason()).isEqualTo("@x < 2");
    }

    @Test
    void measuresLargeProjectWith225Combinations() throws Exception {
        StringBuilder xml = new StringBuilder("<Root>");
        int[] sizes = {5, 5, 3, 3};
        for (int i = 0; i < sizes.length; i++) {
            xml.append("<p").append(i).append("Spec>");
            for (int j = 0; j < sizes[i]; j++) xml.append("<O").append(j).append("/>");
            xml.append("</p").append(i).append("Spec>");
        }
        tree = xml.append("</Root>").toString();
        for (int j = 0; j < 10; j++) vars.add("Root:v" + j + ",double,0,0,10");
        constraints.add("Root:if (@v0 >= 5) then (@v1 < 5) else true()");
        constraints.add("Root:@v2 + @v3 <= 20");
        constraints.add("Root:@v4 >= 0");
        for (int i = 0; i < 900; i++) {
            var choices = new ArrayList<String>();
            int index = i / 4;
            for (int j = 0; j < sizes.length; j++) {
                choices.add("p" + j + "Spec=O" + index % sizes[j]);
                index /= sizes[j];
            }
            String[] values = new String[10];
            for (int j = 0; j < 10; j++) values[j] = "Root:v" + j + ",double," + ((i + j) % 5);
            sample(String.join("; ", choices), values);
        }
        var context = prepare();
        long start = System.nanoTime();
        var r = PairwiseProject.calculate(context, 10);
        System.out.printf("Pairwise coverage (900 scenarios, 225 combinations, 3 constraints): %.3f s%n",
                (System.nanoTime() - start) / 1e9);
        assertThat(r.outside()).isZero();
        assertThat(r.pairs()).hasSize(91);
        assertThat(r.unreachable()).isEqualTo(25);
    }

    @Test
    void uniqueNamesOmitPathsAndTypesButKeepFullTooltips() throws Exception {
        tree = "<Root><runwaySpec><A/><B/></runwaySpec><Weather/></Root>";
        vars.add("Root/Weather:VisibilityM,double,100,0,500");
        var result = calculate();
        var table = new PairwiseCoveragePanel.Pairs(result);
        assertThat(table.getValueAt(0, 0)).isEqualTo("runwaySpec");
        assertThat(table.getValueAt(0, 1)).isEqualTo("VisibilityM");
        assertThat(table.path(0, 1)).isEqualTo("Root/Weather/VisibilityM");
        assertThat(PairwiseCoveragePanel.unreadableNotice(result)).isEmpty();
    }

    @Test
    void duplicateNamesIncludeTheirEntities() throws Exception {
        tree = "<Root><TrafficDec><EgoAC/><IntruderAC/></TrafficDec></Root>";
        vars.add("Root/TrafficDec/EgoAC:altitude,double,100,0,500");
        vars.add("Root/TrafficDec/IntruderAC:altitude,double,200,0,500");
        var table = new PairwiseCoveragePanel.Pairs(calculate());
        assertThat(table.getValueAt(0, 0)).isEqualTo("EgoAC / altitude");
        assertThat(table.getValueAt(0, 1)).isEqualTo("IntruderAC / altitude");
        assertThat(table.path(0, 0)).isEqualTo("Root/TrafficDec/EgoAC/altitude");
    }

    @Test
    void missingFolderIsUnreadableAndDoesNotCountAsOutside() throws Exception {
        xy();
        scenarios.add(new ScenarioReference("Missing", Set.of()));
        var result = calculate();
        assertThat(result.unreadable()).isOne();
        assertThat(result.outside()).isZero();
        assertThat(result.covered()).isZero();
    }

    @Test
    void unreadableInputsDoNotPreventCountingOtherScenarios() throws Exception {
        options();
        vars.add("Root:x,double,0,0,10");
        Files.createDirectory(project.resolve("NoVariables"));
        scenarios.add(new ScenarioReference("NoVariables", Set.of()));
        catalog.add("{\"scenario\":{\"name\":\"NoVariables\",\"combination\":\"ModeSpec=A\"}}");
        Files.writeString(sample("ModeSpec=A").resolve("Demo.ssdvar"), "corrupt");
        sample("ModeSpec=Unknown", "Root:x,double,1");
        sample("ModeSpec=B", "Root:x,double,11");
        sample("ModeSpec=A", "Root:x,double,2");
        var result = calculate();
        assertThat(result.unreadable()).isEqualTo(3);
        assertThat(result.outside()).isOne();
        assertThat(result.covered()).isOne();
        assertThat(PairwiseCoveragePanel.unreadableNotice(result)).contains("3 scenarios could not be read");
    }
}
