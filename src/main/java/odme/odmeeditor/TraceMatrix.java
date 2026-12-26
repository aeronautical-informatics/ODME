package odme.odmeeditor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Display and CSV share the same ordered, read-only snapshot, including the total row. */
record TraceMatrix(List<String> headers, List<String> tips, List<List<String>> rows, int treeColumn) {
    static final String LINK = "✓";

    static String dataset(DynamicScenarios.Entry entry) {
        String name = DatasetReport.datasetName(entry.dataset());
        return name.isEmpty() ? "Unassigned" : name;
    }

    static TraceMatrix build(OperationalScenarios data, DynamicScenarios dynamic) {
        var order = Comparator.comparing((String s) -> s.equals("Unassigned")).thenComparing(DatasetReport.DATASET_ORDER);
        var totals = new TreeMap<String, Integer>(order);
        var counts = new HashMap<String, Map<String, Integer>>();
        for (var entry : dynamic.traceEntries()) {
            String dataset = dataset(entry);
            totals.merge(dataset, 1, Integer::sum);
            if (!entry.tree().isBlank()) {
                counts.computeIfAbsent(entry.tree(), key -> new HashMap<>()).merge(dataset, 1, Integer::sum);
            }
        }
        var headers = new ArrayList<String>();
        var tips = new ArrayList<String>();
        var links = new ArrayList<List<String>>();
        headers.add("Operational scenario");
        tips.add("");
        for (int i = 0; i < data.requirementCount(); i++) {
            var requirement = data.requirement(i);
            headers.add(requirement.path("id").asText());
            tips.add((requirement.path("name").asText() + "\n" + requirement.path("text").asText()).strip());
            links.add(data.scenarioIds(i));
        }
        int treeColumn = headers.size();
        headers.add("Behavior tree");
        headers.addAll(totals.keySet());
        tips.addAll(Collections.nCopies(1 + totals.size(), ""));
        int[] linked = new int[links.size()];
        var rows = new ArrayList<List<String>>();
        for (int i = 0; i < data.size(); i++) {
            var scenario = data.get(i);
            var row = new ArrayList<String>();
            row.add(OperationalScenarios.label(scenario));
            for (int r = 0; r < links.size(); r++) {
                boolean present = links.get(r).contains(scenario.path("id").asText());
                if (present) linked[r]++;
                row.add(present ? LINK : "");
            }
            String tree = scenario.path("behaviorTree").asText();
            var found = counts.getOrDefault(tree, Map.of());
            row.add(tree.isBlank() ? "No behavior tree" : tree + (found.isEmpty() ? " (not found)" : ""));
            for (String dataset : totals.keySet()) row.add(found.getOrDefault(dataset, 0).toString());
            rows.add(List.copyOf(row));
        }
        var total = new ArrayList<String>();
        total.add("Total");
        for (int count : linked) total.add(Integer.toString(count));
        total.add("");
        totals.values().forEach(count -> total.add(count.toString()));
        rows.add(List.copyOf(total));
        return new TraceMatrix(List.copyOf(headers), List.copyOf(tips), List.copyOf(rows), treeColumn);
    }

    /** Row -1 denotes the header. */
    boolean gap(int row, int column) {
        int last = rows.size() - 1;
        if (row < 0 || row == last) {
            return column > 0 && column < treeColumn && rows.get(last).get(column).equals("0");
        }
        var values = rows.get(row);
        if (column == 0) return !values.subList(1, treeColumn).contains(LINK);
        return column == treeColumn && values.subList(treeColumn + 1, values.size()).stream().allMatch("0"::equals);
    }
}
