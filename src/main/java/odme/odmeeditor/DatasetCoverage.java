package odme.odmeeditor;

import odme.odmeeditor.StructuralCoverageSupport.CoverageContext;
import odme.odmeeditor.StructuralCoverageSupport.CoverageReport;
import odme.odmeeditor.StructuralCoverageSupport.ParameterSelectionRow;
import odme.odmeeditor.StructuralCoverageSupport.ScenarioReference;
import odme.odmeeditor.StructuralCoverageSupport.ScenarioSnapshot;
import odme.sampling.PairwiseCoverage;
import odme.sampling.PairwiseCoverage.Result;

import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableModel;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** One opening of Estimate Coverage. The first selection always represents the original project. */
final class DatasetCoverage {
    record Selection(String name, CoverageContext context, Set<String> omitted, String countedAgainst) {
        int scenarios() { return context.scenarioReferences().size(); }
        @Override public String toString() { return name; }
    }

    record Estimate(Selection selection, CoverageReport report, PairwiseView pairs) {}

    private final PairwiseProject project;
    private final List<Selection> selections;
    private final String error;
    private int bucketCount;
    private final Map<Set<String>, Result> domains = new HashMap<>();
    private final Map<Selection, Result> results = new HashMap<>();

    private DatasetCoverage(PairwiseProject project, List<Selection> selections, String error) {
        this.project = project;
        this.selections = List.copyOf(selections);
        this.error = error;
    }

    List<Selection> selections() { return selections; }
    String error() { return error; }

    static DatasetCoverage load(CoverageContext context) throws Exception {
        var entries = ScenarioCatalog.load(context.projectDirectory()).scenarios();
        var project = PairwiseProject.load(context, entries);
        var selections = new ArrayList<Selection>();
        selections.add(new Selection("All scenarios", context, Set.of(), "Whole ODD"));
        List<String> held;
        try {
            held = DatasetReport.readHeldOut(context.projectDirectory());
        } catch (IOException ex) {
            return new DatasetCoverage(project, selections, ex.getMessage());
        }

        var assignments = new HashMap<String, String>();
        for (var entry : entries) assignments.put(entry.name(), DatasetReport.datasetName(entry.dataset()));
        var groups = new TreeMap<String, List<ScenarioReference>>(DatasetReport.DATASET_ORDER);
        for (var ref : context.scenarioReferences()) {
            String name = assignments.getOrDefault(ref.scenarioName(), "");
            groups.computeIfAbsent(name, key -> new ArrayList<>()).add(ref);
        }
        var unassigned = groups.remove("");
        if (!groups.isEmpty()) {
            groups.forEach((name, refs) -> selections.add(select(project, context, name, refs, held)));
            if (unassigned != null) selections.add(select(project, context, "Unassigned", unassigned, held));
        }
        return new DatasetCoverage(project, selections, null);
    }

    private static String shortName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static Selection select(PairwiseProject project, CoverageContext whole, String name,
                                    List<ScenarioReference> refs, List<String> held) {
        var readable = refs.stream().map(ref -> project.choices(ref.scenarioName())).filter(Objects::nonNull).toList();
        var omitted = new HashSet<String>();
        var descriptions = new ArrayList<String>();
        for (var spec : project.options().entrySet()) {
            String path = spec.getKey();
            String prefix = shortName(path) + "=";
            var reserved = spec.getValue().stream().filter(v -> held.contains(prefix + v)).toList();
            if (reserved.isEmpty()) continue;
            var used = readable.stream().map(choices -> choices.get(path)).filter(Objects::nonNull).toList();
            boolean only = !readable.isEmpty() && used.size() == readable.size() && reserved.containsAll(used);
            var unused = reserved.stream().filter(v -> !used.contains(v)).toList();
            for (String value : spec.getValue()) {
                if (unused.contains(value) || only && !reserved.contains(value)) omitted.add(path + "/" + value);
            }
            if (only && (reserved.size() < spec.getValue().size() || !unused.isEmpty())) {
                descriptions.add("Only " + reserved.stream().filter(used::contains)
                        .map(v -> prefix + v).collect(Collectors.joining(", ")));
            } else if (!unused.isEmpty()) {
                descriptions.add("Without " + unused.stream().map(v -> prefix + v).collect(Collectors.joining(", ")));
            }
        }

        var parameters = whole.parameterDefinitions().stream().filter(p -> included(p.pathDisplay(), omitted)).toList();
        var options = whole.structuralOptions().stream().filter(o -> included(o.pathDisplay(), omitted)).toList();
        var context = new CoverageContext(whole.projectName(), whole.projectDirectory(), parameters, options, refs);
        return new Selection(name, context, Set.copyOf(omitted),
                descriptions.isEmpty() ? "Whole ODD" : String.join("; ", descriptions));
    }

    private static boolean included(String display, Set<String> omitted) {
        String path = display.replace(" > ", "/");
        if (path.startsWith("start/")) path = path.substring(6);
        for (String branch : omitted) {
            if (path.equals(branch) || path.startsWith(branch + "/")) return false;
        }
        return true;
    }

    // Only bucket changes invalidate the search. Editing exclusions just filters these immutable results.
    PairwiseView pairwise(Selection selection, int buckets, PairExclusions settings) {
        var all = selections.get(0);
        if (bucketCount != buckets) {
            domains.clear();
            results.clear();
            bucketCount = buckets;
        }
        var whole = domains.computeIfAbsent(Set.of(), key -> project.whole(all.context(), buckets));
        if (selection == all) return new PairwiseView(whole, settings);
        var result = results.computeIfAbsent(selection, set -> {
            var shared = domains.computeIfAbsent(set.omitted(), omitted ->
                    PairwiseCoverage.calculatePart(project.combinations(omitted, null), whole));
            var names = set.context().scenarioReferences().stream().map(ScenarioReference::scenarioName)
                    .collect(Collectors.toSet());
            return PairwiseCoverage.recount(project.combinations(set.omitted(), names), shared,
                    project.unreadable(set.context()));
        });
        return new PairwiseView(result, settings, whole);
    }

    private ScenarioSnapshot resolved(ScenarioSnapshot snapshot) {
        var choices = project.choices(snapshot.scenarioName());
        if (choices == null || choices.isEmpty()) return snapshot;
        // Preserve other pruning decisions and use the same specialization choices as the pairwise grids.
        var keys = new HashSet<>(snapshot.selectedStructuralKeys());
        keys.removeIf(key -> key.contains("Spec="));
        choices.forEach((path, value) -> keys.add(shortName(path) + "=" + value));
        return new ScenarioSnapshot(snapshot.scenarioName(), keys, snapshot.treePathVariants(), snapshot.variableValues());
    }

    List<Estimate> calculate(List<ParameterSelectionRow> rows, int buckets) throws IOException {
        var all = selections.get(0);
        var settings = PairExclusions.load(all.context().projectDirectory());
        var snapshots = StructuralCoverageSupport.snapshots(all.context());
        var byName = new HashMap<String, ScenarioSnapshot>();
        if (selections.size() > 1) {
            for (var snapshot : snapshots) byName.put(snapshot.scenarioName(), resolved(snapshot));
        }
        var estimates = new ArrayList<Estimate>();
        for (var selection : selections) {
            var context = selection.context();
            var members = selection == all ? snapshots : context.scenarioReferences().stream()
                    .map(ref -> byName.get(ref.scenarioName())).filter(Objects::nonNull).toList();
            estimates.add(new Estimate(selection, StructuralCoverageSupport.analyze(context, rows, members),
                    pairwise(selection, buckets, settings)));
        }
        return List.copyOf(estimates);
    }

    static TableModel table(List<Estimate> estimates) {
        return new AbstractTableModel() {
            private final String[] headers = {"Data set", "Scenarios", "Counted against", "Pruning", "Parameters",
                    "Pairwise covered", "Pairwise reachable", "Pairwise coverage", "Outside ODD"};
            @Override public int getRowCount() { return estimates.size(); }
            @Override public int getColumnCount() { return headers.length; }
            @Override public String getColumnName(int col) { return headers[col]; }
            @Override public Object getValueAt(int row, int col) {
                var estimate = estimates.get(row);
                var report = estimate.report();
                var pairs = estimate.pairs().counted();
                return switch (col) {
                    case 0 -> estimate.selection().name();
                    case 1 -> estimate.selection().scenarios();
                    case 2 -> estimate.selection().countedAgainst();
                    case 3 -> report.coveredStructuralOptions() + " / " + report.totalStructuralOptions();
                    case 4 -> report.coveredParameterBins() + " / " + report.totalParameterBins();
                    case 5 -> pairs.covered();
                    case 6 -> pairs.reachable();
                    case 7 -> PairwiseCoveragePanel.percent(pairs.percent());
                    case 8 -> pairs.outside();
                    default -> throw new IndexOutOfBoundsException();
                };
            }
        };
    }
}
