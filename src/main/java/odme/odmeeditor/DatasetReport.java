package odme.odmeeditor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** One opening of the report. Only the held-out policy can change after the disk scan. */
final class DatasetReport {
    private static final String TRAINING = "Training";
    private static final String VALIDATION = "Validation";
    private static final String NOT_SEPARATED = "not separated";
    private static final ObjectMapper JSON = new ObjectMapper();
    static final Comparator<String> DATASET_ORDER = Comparator
            .comparingInt((String name) -> name.equals(TRAINING) ? 0 : name.equals(VALIDATION) ? 1 : 2)
            .thenComparing(name -> name.isEmpty() ? "Unassigned" : name)
            .thenComparing(Comparator.naturalOrder());

    record Scenario(String name, String dataset, String seed, String combination,
                    List<String> elements, boolean dynamic) {
        boolean development() {
            return dataset.equals(TRAINING) || dataset.equals(VALIDATION);
        }
    }

    record Row(String name, List<Scenario> scenarios, int dynamicCount, List<String> seeds,
               Set<String> combinations, Set<String> shared, String separatedBy) {
        int staticCount() { return scenarios.size() - dynamicCount; }
    }

    record Failure(String name, String reason) {}

    record Check(int id, String name, String result, List<Failure> failures) {
        boolean failed() { return !failures.isEmpty(); }
    }

    private final Path project;
    private final List<Scenario> scenarios;
    private final List<String> elements;
    private final Map<String, List<Scenario>> groups;
    private final List<Check> fixedChecks;
    private List<String> heldOut;
    private List<Row> rows;
    private List<Check> checks;

    static DatasetReport load(Path project, ScenarioCatalog catalog) throws IOException {
        List<Scenario> scenarios = new ArrayList<>();
        for (var entry : catalog.scenarios()) {
            if ("InitScenario".equals(entry.name())) {
                continue;
            }
            String combination = entry.combination();
            List<String> elements = Arrays.stream(combination.split(";")).map(String::trim)
                    .filter(e -> !e.isEmpty()).sorted().toList();
            boolean dynamic = ScenarioContent.validName(entry.name()) && catalog.hasBehaviorTree(entry.name());
            scenarios.add(new Scenario(entry.name(), datasetName(entry.dataset()), entry.seed(),
                    combination, elements, dynamic));
        }
        return new DatasetReport(project.toAbsolutePath().normalize(), List.copyOf(scenarios));
    }

    private DatasetReport(Path project, List<Scenario> scenarios) throws IOException {
        this.project = project;
        this.scenarios = scenarios;
        elements = scenarios.stream().flatMap(s -> s.elements().stream()).distinct().sorted().toList();
        groups = scenarios.stream().collect(Collectors.groupingBy(Scenario::dataset,
                () -> new TreeMap<>(DATASET_ORDER), Collectors.toUnmodifiableList()));
        var counts = scenarios.stream().collect(Collectors.groupingBy(Scenario::name, Collectors.counting()));
        fixedChecks = List.of(
                check(1, "Every scenario has a dataset", true,
                        failures(s -> s.dataset().isEmpty(), "No dataset assigned")),
                check(2, "Scenario names are unique", true,
                        failures(s -> counts.get(s.name()) > 1, "Duplicate scenario name")),
                check(3, "Content is unique across datasets", true, ScenarioContent.compare(project, scenarios)),
                check(4, "No dynamic scenarios in Training or Validation", true,
                        failures(s -> s.development() && s.dynamic(), "Behavior tree in Training or Validation")));
        recompute(readHeldOut(project));
    }

    static List<String> readHeldOut(Path project) throws IOException {
        var saved = settings(project).get("heldOut");
        Set<String> values = new LinkedHashSet<>();
        if (saved != null) {
            if (!saved.isArray()) {
                throw new IOException("Expected a heldOut array in datasets.json");
            }
            for (var value : saved) {
                if (!value.isTextual()) {
                    throw new IOException("Expected a string in the heldOut array");
                }
                values.add(value.textValue());
            }
        }
        return List.copyOf(values);
    }

    static String datasetName(String name) {
        if (TRAINING.equalsIgnoreCase(name)) {
            return TRAINING;
        }
        if (VALIDATION.equalsIgnoreCase(name)) {
            return VALIDATION;
        }
        return name.isBlank() ? "" : name;
    }

    Path project() { return project; }
    List<String> elements() { return elements; }
    List<String> heldOut() { return heldOut; }
    List<Row> rows() { return rows; }
    List<Check> checks() { return checks; }
    String result() { return checks.stream().anyMatch(Check::failed) ? "fail" : "pass"; }

    String header() {
        long failed = checks.stream().filter(Check::failed).count();
        long skipped = checks.stream().filter(c -> "not applicable".equals(c.result())).count();
        String text = failed == 0 ? "Pass" : "Fail";
        long count = failed == 0 ? skipped : failed;
        if (count > 0) {
            text += " \u00b7 " + count + (count == 1 ? " check" : " checks")
                    + (failed == 0 ? " not applicable" : " failed");
        }
        if (!groups.containsKey(TRAINING)) {
            text += " \u00b7 No dataset named Training";
        }
        return text;
    }

    private static ObjectNode settings(Path project) throws IOException {
        Path path = project.resolve("datasets.json");
        if (Files.notExists(path)) {
            return JSON.createObjectNode();
        }
        if (JSON.readTree(path.toFile()) instanceof ObjectNode object) {
            return object;
        }
        throw new IOException("Expected a JSON object in datasets.json");
    }

    void setHeldOut(List<String> values) throws IOException {
        var next = values.stream().distinct().toList();
        if (next.equals(heldOut)) {
            return;
        }
        ObjectNode settings = settings(project);
        settings.set("heldOut", JSON.valueToTree(next));
        Path temp = Files.createTempFile(project, "datasets-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), settings);
            Files.move(temp, project.resolve("datasets.json"), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        recompute(next);
    }

    private List<Failure> failures(Predicate<Scenario> condition, String reason) {
        return scenarios.stream().filter(condition).map(s -> new Failure(s.name(), reason)).distinct().toList();
    }

    private static Check check(int id, String name, boolean applies, List<Failure> failures) {
        String result = !applies ? "not applicable" : failures.isEmpty() ? "pass" : "fail";
        return new Check(id, name, result, List.copyOf(failures));
    }

    private void recompute(List<String> values) {
        heldOut = values;
        var training = groups.getOrDefault(TRAINING, List.of());
        var trainingCombinations = combinations(training);
        var trainingSeeds = training.stream().map(Scenario::seed).collect(Collectors.toSet());
        List<Row> summary = new ArrayList<>();
        List<Failure> overlap = new ArrayList<>();
        for (var group : groups.entrySet()) {
            var members = group.getValue();
            String dataset = group.getKey();
            var used = combinations(members);
            var shared = new LinkedHashSet<>(used);
            shared.retainAll(trainingCombinations);
            var seeds = members.stream().map(Scenario::seed).filter(s -> !s.isBlank()).distinct()
                    .sorted(Comparator.comparingLong(DatasetReport::seedValue).thenComparing(Comparator.naturalOrder()))
                    .toList();
            int dynamic = (int) members.stream().filter(Scenario::dynamic).count();
            String separation = dataset.equals(TRAINING) || dataset.isEmpty() || training.isEmpty() ? ""
                    : separation(members, dynamic, trainingSeeds);
            summary.add(new Row(dataset.isEmpty() ? "Unassigned" : dataset, members, dynamic, seeds,
                    used, Collections.unmodifiableSet(shared), separation));
            if (NOT_SEPARATED.equals(separation)) {
                members.forEach(s -> overlap.add(new Failure(s.name(), dataset + " is not separated from Training")));
            }
        }
        rows = List.copyOf(summary);
        var updated = new ArrayList<>(fixedChecks);
        List<Failure> leaks = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            if (scenario.development()) {
                var found = heldOut.stream().filter(scenario.elements()::contains).toList();
                if (!found.isEmpty()) {
                    leaks.add(new Failure(scenario.name(), scenario.dataset() + " contains " + String.join("; ", found)));
                }
            }
        }
        updated.add(check(5, "No held-out elements in Training or Validation", !heldOut.isEmpty(), leaks));
        updated.add(check(6, "All other datasets are separated from Training", !training.isEmpty(), overlap));
        checks = List.copyOf(updated);
    }

    private static long seedValue(String seed) {
        try {
            return Long.parseLong(seed);
        } catch (NumberFormatException ex) {
            return Long.MAX_VALUE;
        }
    }

    private static Set<String> combinations(List<Scenario> members) {
        Set<String> combinations = new LinkedHashSet<>();
        members.stream().map(Scenario::elements).filter(elements -> !elements.isEmpty())
                .map(elements -> String.join("; ", elements)).forEach(combinations::add);
        return Collections.unmodifiableSet(combinations);
    }

    private String separation(List<Scenario> members, int dynamic, Set<String> trainingSeeds) {
        for (String element : heldOut) {
            if (members.stream().allMatch(s -> s.elements().contains(element))) {
                return "held-out element: " + element;
            }
        }
        if (dynamic == members.size()) {
            return "behavior trees";
        }
        // An unknown seed cannot establish independent sampling.
        if (trainingSeeds.stream().noneMatch(String::isBlank)
                && members.stream().allMatch(s -> !s.seed().isBlank() && !trainingSeeds.contains(s.seed()))) {
            return "different seed";
        }
        return NOT_SEPARATED;
    }
}
