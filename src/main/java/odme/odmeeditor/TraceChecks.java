package odme.odmeeditor;

import behaviourtreetograph.BehaviourXmlWorkflow;
import com.fasterxml.jackson.databind.JsonNode;
import odme.odmeeditor.StructuralCoverageSupport.CoverageContext;
import odme.odmeeditor.StructuralCoverageSupport.ScenarioReference;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Audit a snapshot of the editor and saved scenarios. No save or update operation is invoked. */
record TraceChecks(List<Check> rows, String error) {
    private static final List<String> NAMES = List.of(
            "Operational scenarios with at least one requirement",
            "Requirements with at least one operational scenario",
            "Operational scenarios with a behavior tree",
            "Dynamic scenarios linked to an operational scenario",
            "Dynamic scenarios that start inside the ODD",
            "Static scenarios with an ODD combination and a seed",
            "Scenarios and requirements with a reviewer and a review date");

    record Case(String name, String reason) {}

    record Check(int number, int passed, int total, String note, List<Case> open) {
        Check {
            open = List.copyOf(open);
        }
        String name() { return NAMES.get(number - 1); }
        String result() { return total == 0 ? "–" : passed + " of " + total; }
        boolean complete() { return total > 0 && passed == total && open.isEmpty(); }
    }

    Check check(int number) { return rows.get(number - 1); }

    static TraceChecks run(Path folder, String project, OperationalScenarios data) {
        var rows = new ArrayList<Check>();
        var missingRequirements = new ArrayList<Case>();
        var missingScenarios = new ArrayList<Case>();
        var missingTrees = new ArrayList<Case>();
        var reviews = new ArrayList<Case>();
        for (int i = 0; i < data.size(); i++) {
            var item = data.get(i);
            String name = OperationalScenarios.label(item);
            if (data.requirementIds(item.path("id").asText()).isEmpty()) {
                missingRequirements.add(new Case(name, "No linked requirement"));
            }
            if (item.path("behaviorTree").asText().isBlank()) missingTrees.add(new Case(name, "No behavior tree"));
            review(item, reviews);
        }
        for (int i = 0; i < data.requirementCount(); i++) {
            var item = data.requirement(i);
            if (data.scenarioIds(i).stream().noneMatch(data::hasScenario)) {
                missingScenarios.add(new Case(OperationalScenarios.label(item), "No linked operational scenario"));
            }
            review(item, reviews);
        }
        rows.add(count(1, data.size(), "", missingRequirements));
        rows.add(count(2, data.requirementCount(), "", missingScenarios));
        rows.add(count(3, data.size(), "", missingTrees));
        String error = "";
        try {
            var catalog = ScenarioCatalog.load(folder);
            var entries = DynamicScenarios.scan(folder, catalog).traceEntries();
            rows.add(links(data, entries));
            Map<String, Boolean> inside = Map.of();
            if (!entries.isEmpty()) {
                try {
                    var refs = entries.stream().map(e -> new ScenarioReference(e.name(), Set.of())).toList();
                    var context = new CoverageContext(project, folder, List.of(), List.of(), refs);
                    inside = PairwiseProject.load(context, catalog.scenarios()).startsInside();
                } catch (Exception ex) {
                    error = "Could not read the ODD. " + ex.getMessage();
                }
            }
            rows.add(starts(data, entries, inside));
            rows.add(statics(catalog));
        } catch (Exception ex) {
            error = "Could not read scenarios. " + ex.getMessage();
            while (rows.size() < 6) rows.add(new Check(rows.size() + 1, 0, 0, "Unavailable", List.of()));
        }
        rows.add(count(7, data.size() + data.requirementCount(),
                data.size() + " scenarios and " + data.requirementCount() + " requirements", reviews));
        return new TraceChecks(List.copyOf(rows), error);
    }

    private static Check count(int number, int total, String note, List<Case> open) {
        return new Check(number, total - open.size(), total, note, open);
    }

    private static void review(JsonNode item, List<Case> open) {
        var missing = new ArrayList<String>();
        if (item.path("reviewedBy").asText().isBlank()) missing.add("reviewer");
        if (item.path("reviewDate").asText().isBlank()) missing.add("review date");
        if (!missing.isEmpty()) open.add(new Case(OperationalScenarios.label(item), "Missing " + String.join(" and ", missing)));
    }

    private static Check links(OperationalScenarios data, List<DynamicScenarios.Entry> entries) {
        int linked = 0;
        int stale = 0;
        var datasets = new TreeMap<String, Integer>(DatasetReport.DATASET_ORDER);
        var open = new ArrayList<Case>();
        for (var entry : entries) {
            var reasons = new ArrayList<String>();
            if (entry.tree().isEmpty()) reasons.add("Behavior tree could not be read");
            else if (data.treeOwner(entry.tree()) < 0) reasons.add(entry.tree() + " has no operational scenario");
            else {
                linked++;
                datasets.merge(TraceMatrix.dataset(entry), 1, Integer::sum);
            }
            String problem = mergedFileProblem(entry, data);
            if (!problem.isEmpty()) {
                stale++;
                reasons.add(problem);
            }
            if (!reasons.isEmpty()) open.add(new Case(entry.name(), String.join(". ", reasons)));
        }
        String note = datasets.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                .map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
        if (stale > 0) {
            note += (note.isEmpty() ? "" : ". ") + stale + (stale == 1 ? " file is" : " files are")
                    + " out of date. Use Update scenario files…";
        }
        return new Check(4, linked, entries.size(), note, open);
    }

    private static String mergedFileProblem(DynamicScenarios.Entry entry, OperationalScenarios data) {
        Path file = entry.folder().resolve("MergedXMLforxsd.xml");
        try {
            if (Files.notExists(file)) return "Merged file is missing";
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return "Merged file could not be read";
            var root = BehaviourXmlWorkflow.parse(Files.readAllBytes(file)).getDocumentElement();
            if (!"entity".equals(root.getTagName())) return "Invalid merged file";
            // Compare against a disposable DOM using the same operation as Update scenario files.
            if (!entry.tree().isEmpty() && OperationalScenarioXml.replaceLinked(root, data, entry.tree())) {
                return "Merged file is out of date";
            }
            return "";
        } catch (Exception ex) {
            return "Merged file could not be read. " + ex.getMessage();
        }
    }

    private static Check starts(OperationalScenarios data, List<DynamicScenarios.Entry> entries,
                                Map<String, Boolean> inside) {
        int intended = 0;
        int unmarked = 0;
        int unreadable = 0;
        var open = new ArrayList<Case>();
        for (var entry : entries) {
            Boolean valid = inside.get(entry.name());
            if (valid == null || entry.tree().isBlank()) {
                unreadable++;
                open.add(new Case(entry.name(), "Scenario could not be read"));
            } else if (!valid) {
                int index = data.treeOwner(entry.tree());
                var flag = index < 0 ? null : data.get(index).path("startOutsideOdd");
                if (flag != null && flag.path("intended").asBoolean()) {
                    intended++;
                    String reason = flag.path("reason").asText();
                    open.add(new Case(entry.name(), "Starts outside the ODD, intended"
                            + (reason.isBlank() ? "" : ": " + reason)));
                } else {
                    unmarked++;
                    open.add(new Case(entry.name(), "Starts outside the ODD, not marked"));
                }
            }
        }
        var notes = new ArrayList<String>();
        if (intended > 0) notes.add(intended + " start outside, marked as intended");
        if (unmarked > 0) notes.add(unmarked + " start outside, not marked");
        if (unreadable > 0) notes.add(unreadable + " could not be read");
        return count(5, entries.size(), String.join(". ", notes), open);
    }

    private static Check statics(ScenarioCatalog catalog) {
        var seeds = new TreeSet<String>();
        var open = new ArrayList<Case>();
        int total = 0;
        for (var item : catalog.scenarios()) {
            if ("InitScenario".equals(item.name())) continue;
            if (ScenarioContent.validName(item.name()) && catalog.hasBehaviorTree(item.name())) continue;
            total++;
            var missing = new ArrayList<String>();
            if (item.combination().isBlank()) missing.add("ODD combination");
            if (item.seed().isBlank()) missing.add("seed");
            else seeds.add(item.seed());
            if (!missing.isEmpty()) open.add(new Case(item.name(), "Missing " + String.join(" and ", missing)));
        }
        return count(6, total, seeds.isEmpty() ? "" : "Seeds " + String.join(", ", seeds), open);
    }
}
