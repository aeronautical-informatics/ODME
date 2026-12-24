package odme.odmeeditor;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** The preview and the write use the same list of actual changes. */
record DatasetAssignment(List<ScenarioCatalog.Scenario> changes, String dataset, long overwrites) {
    enum Scope { SELECTED, SEED, PREFIX, ELEMENT, BEHAVIOR }

    static DatasetAssignment plan(ScenarioCatalog catalog, Scope scope, String filter,
                                  Set<String> selected, String dataset) {
        var changes = catalog.scenarios().stream()
                .filter(s -> !s.name().isBlank() && !"InitScenario".equals(s.name()))
                .filter(s -> !dataset.equals(s.dataset()))
                .filter(s -> switch (scope) {
                    case SELECTED -> selected.contains(s.name());
                    case SEED -> !filter.isBlank() && filter.equals(s.seed());
                    case PREFIX -> !filter.isBlank() && s.name().startsWith(filter);
                    case ELEMENT -> elements(s).anyMatch(filter::equals);
                    case BEHAVIOR -> catalog.hasBehaviorTree(s.name());
                }).toList();
        long overwrites = changes.stream().filter(s -> !s.dataset().isEmpty()).count();
        return new DatasetAssignment(changes, dataset, overwrites);
    }

    static List<String> elements(ScenarioCatalog catalog) {
        return catalog.scenarios().stream().flatMap(DatasetAssignment::elements).distinct().sorted().toList();
    }

    private static Stream<String> elements(ScenarioCatalog.Scenario scenario) {
        return Arrays.stream(scenario.combination().split(";")).map(String::trim).filter(e -> !e.isEmpty());
    }

    void apply() {
        changes.forEach(s -> s.assign(dataset));
    }
}
