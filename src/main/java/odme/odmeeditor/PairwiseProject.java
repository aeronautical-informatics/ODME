package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import odme.sampling.CurrentModelScenarioBuilder;
import odme.sampling.PairwiseCoverage;
import odme.sampling.PairwiseCoverage.Combination;
import odme.sampling.PairwiseCoverage.Rule;
import odme.sampling.PairwiseCoverage.Variable;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import javax.swing.tree.TreePath;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Translate saved ODME trees and metadata into the independent pairwise calculation. */
final class PairwiseProject {
    private final Map<String, List<String>> options = new LinkedHashMap<>();
    private final List<Variant> variants;
    private final Map<String, Map<String, String>> selections = new HashMap<>();
    private final Multimap<TreePath, String> variables;
    private final Multimap<TreePath, String> constraints;
    private final CurrentModelScenarioBuilder builder = new CurrentModelScenarioBuilder();

    private PairwiseProject(Path base) throws Exception {
        readTree(Path.of(base + ".xml"), options);
        variables = DynamicTree.readSerializedMultimapIfExists(Path.of(base + ".ssdvar").toFile());
        constraints = DynamicTree.loadConstraintsWithFallback(base.toString());
        if (!constraints.isEmpty()) {
            var resolver = builder.constraintReferenceResolver(variables);
            constraints.forEach((path, rule) -> resolver.validateKnownReferences(rule, path));
        }
        variants = variants();
    }

    static PairwiseCoverage.Result calculate(StructuralCoverageSupport.CoverageContext context, int buckets)
            throws Exception {
        var project = load(context, ScenarioCatalog.load(context.projectDirectory()).scenarios());
        return project.whole(context, buckets);
    }

    static PairwiseProject load(StructuralCoverageSupport.CoverageContext context,
                                List<ScenarioCatalog.Scenario> entries) throws Exception {
        Path directory = context.projectDirectory();
        var project = new PairwiseProject(directory.resolve(context.projectName()));
        var stored = new HashMap<String, String>();
        for (var entry : entries) {
            // Legacy remarks can be stale after a manual edit. Prefer the actual scenario tree
            // when no combination was stored.
            stored.put(entry.name(), java.util.Objects.toString(entry.data().get("combination"), ""));
        }
        for (var ref : context.scenarioReferences()) {
            String name = ref.scenarioName();
            try {
                Path base = directory.resolve(name).resolve(context.projectName());
                var selected = select(project.variants, stored.getOrDefault(name, ""), base);
                if (selected == null) continue;
                selected.addSample(base, name);
                project.selections.put(name, selected.choices);
            } catch (IOException | SAXException | ClassNotFoundException
                     | ClassCastException | InvalidPathException | SecurityException ex) {
                // A missing folder, unreadable variables or broken scenario tree is not an ODD violation.
            }
        }
        return project;
    }

    /** Missing names are unreadable, as in the coverage report. */
    Map<String, Boolean> startsInside() {
        var result = new HashMap<String, Boolean>();
        for (var variant : variants) {
            if (variant.samples.isEmpty()) continue;
            var inside = PairwiseCoverage.startsInside(variant.combination(null));
            for (int i = 0; i < inside.size(); i++) result.put(variant.samples.get(i).name(), inside.get(i));
        }
        return result;
    }

    Map<String, List<String>> options() { return options; }
    Map<String, String> choices(String name) { return selections.get(name); }

    int unreadable(StructuralCoverageSupport.CoverageContext context) {
        return (int) context.scenarioReferences().stream()
                .filter(ref -> !selections.containsKey(ref.scenarioName())).count();
    }

    PairwiseCoverage.Result whole(StructuralCoverageSupport.CoverageContext context, int buckets) {
        return PairwiseCoverage.calculate(combinations(Set.of(), null), buckets, unreadable(context));
    }

    List<Combination> combinations(Set<String> omitted, Set<String> members) {
        return variants.stream().filter(v -> v.choices.entrySet().stream()
                        .noneMatch(e -> omitted.contains(e.getKey() + "/" + e.getValue())))
                .map(v -> v.combination(members)).toList();
    }

    /** Read paths directly from the saved model, without expanding combinations or filtering fixed ranges. */
    static List<String> savedParameterPaths(Path project, String name) throws Exception {
        var specs = new LinkedHashMap<String, List<String>>();
        var nodes = readTree(project.resolve(name + ".xml"), specs);
        var paths = new LinkedHashSet<>(specs.keySet());
        var metadata = DynamicTree.readSerializedMultimapIfExists(project.resolve(name + ".ssdvar").toFile());
        metadata.forEach((key, raw) -> {
            String original = path(key);
            if (!nodes.contains(pruned(original))) return;
            String variable = raw.split(",", 2)[0].trim();
            if (!variable.isEmpty()) paths.add(axis(original) + "/" + variable);
        });
        return List.copyOf(paths);
    }

    private static Set<String> readTree(Path file, Map<String, List<String>> specs) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var root = factory.newDocumentBuilder().parse(file.toFile()).getDocumentElement();
        var paths = new HashSet<String>();
        visit(root, "", specs, paths);
        return paths;
    }

    private static void visit(Element node, String parent, Map<String, List<String>> specs, Set<String> paths) {
        String name = node.getTagName();
        String path = parent.isEmpty() ? (name.equals("start") ? "" : name) : parent + "/" + name;
        paths.add(pruned(path));
        var children = new ArrayList<String>();
        if (name.endsWith("Spec")) specs.put(path, children);
        for (var child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element) {
                children.add(element.getTagName());
                visit(element, path, specs, paths);
            }
        }
    }

    // Visit parents before nested choices. Only expand specializations on the active branch.
    private List<Variant> variants() {
        List<Map<String, String>> selections = List.of(Map.of());
        for (var spec : options.entrySet()) {
            var next = new ArrayList<Map<String, String>>();
            if (spec.getValue().isEmpty()) throw new IllegalArgumentException("No options for " + spec.getKey());
            for (var prefix : selections) {
                if (!active(spec.getKey(), prefix)) {
                    next.add(prefix);
                    continue;
                }
                for (String value : spec.getValue()) {
                    var copy = new LinkedHashMap<>(prefix);
                    copy.put(spec.getKey(), value);
                    next.add(copy);
                }
            }
            selections = next;
        }
        return selections.stream().map(this::build).toList();
    }

    private static boolean active(String path, Map<String, String> choices) {
        for (var entry : choices.entrySet()) {
            String prefix = entry.getKey() + "/";
            if (path.startsWith(prefix) && !(path + "/").startsWith(prefix + entry.getValue() + "/")) return false;
        }
        return true;
    }

    private static String pruned(String path) {
        return Arrays.stream(path.split("/")).filter(s -> !s.endsWith("Spec") && !s.equals("start"))
                .collect(Collectors.joining("/"));
    }

    private static String path(TreePath key) {
        return Arrays.stream(key.getPath()).map(Object::toString).collect(Collectors.joining("/"));
    }

    // Remove only option labels. Keeping each specialization and all intervening nodes distinct
    // lets the same variable in sibling options share an axis without merging unrelated paths.
    private static String axis(String path) {
        return path.replaceAll("Spec/[^/]+", "Spec");
    }

    private static Multimap<TreePath, String> prune(Multimap<TreePath, String> metadata,
                                                    Map<String, String> choices, Map<TreePath, String> paths) {
        var result = ArrayListMultimap.<TreePath, String>create();
        metadata.asMap().forEach((key, values) -> {
            String original = path(key);
            if (active(original, choices) && !original.endsWith("Spec")) {
                var target = new TreePath(pruned(original).split("/"));
                if (paths != null) paths.put(target, original);
                result.putAll(target, values);
            }
        });
        return result;
    }

    private Variant build(Map<String, String> choices) {
        var paths = new HashMap<TreePath, String>();
        var vars = prune(variables, choices, paths);
        var rules = prune(constraints, choices, null);
        // Same order as automatic generation: validate the whole model, drop pruned references,
        // then canonicalize the remaining constraints using only variables in this combination.
        if (!rules.isEmpty()) {
            var resolver = builder.constraintReferenceResolver(vars);
            rules.entries().removeIf(e -> !resolver.missingReferences(e.getValue(), e.getKey()).isEmpty());
        }
        var model = builder.buildFromMetadata(vars, rules);
        var axes = new ArrayList<Variable>();
        var selections = new ArrayList<String>();
        var branches = new ArrayList<String>();
        choices.forEach((key, value) -> {
            var labels = options.get(key);
            int i = labels.indexOf(value);
            axes.add(new Variable(key, "option", null, i, i, labels));
            selections.add(key.substring(key.lastIndexOf('/') + 1) + "=" + value);
            branches.add(pruned(key + "/" + value));
        });
        var keys = new HashMap<String, String>();
        for (var binding : model.bindings()) {
            var p = binding.parameter();
            if ("fixed".equals(p.getType())) continue;
            String original = paths.get(binding.path());
            String suffix = "/" + binding.variableName();
            boolean bool = "boolean".equals(p.getType());
            axes.add(new Variable(axis(original) + suffix, p.getType(), p.getName(),
                    bool ? 0 : p.getMin(), bool ? 1 : p.getMax(), bool ? List.of("false", "true") : List.of()));
            keys.put(pruned(original) + suffix, p.getName());
        }
        var scenario = model.scenario();
        var checks = scenario.getConstraint().stream().map(c -> new Rule(c, scenario.getConstraintSourceText(c))).toList();
        return new Variant(choices, selections, branches, keys, axes, checks, new ArrayList<>());
    }

    private static Variant select(List<Variant> variants, String combination, Path base) throws Exception {
        if (!combination.isBlank()) {
            var selected = Arrays.stream(combination.split(";")).map(String::trim)
                    .map(value -> value.replaceAll("\\s*=\\s*", "=")).toList();
            // The generator writes repeated names in tree order.
            for (var variant : variants) if (variant.selections.equals(selected)) return variant;
            var matching = variants.stream().filter(v -> v.selections.size() == selected.size()
                    && v.selections.containsAll(selected) && selected.containsAll(v.selections)).toList();
            if (matching.size() == 1) return matching.get(0);
            variants = matching;
        }
        if (variants.size() == 1) return variants.get(0);
        Path file = Path.of(base + ".xml");
        if (variants.isEmpty() || !Files.isRegularFile(file)) return null;
        var paths = readTree(file, new LinkedHashMap<>());
        Variant found = null;
        for (var variant : variants) {
            if (paths.containsAll(variant.branches)) {
                if (found != null) return null;
                found = variant;
            }
        }
        return found;
    }

    private record Sample(String name, Map<String, Double> values) {}

    private record Variant(Map<String, String> choices, List<String> selections, List<String> branches,
                           Map<String, String> keys, List<Variable> axes, List<Rule> rules, List<Sample> samples) {
        Combination combination(Set<String> members) {
            return new Combination(axes, rules, samples.stream()
                    .filter(sample -> members == null || members.contains(sample.name)).map(Sample::values).toList());
        }

        void addSample(Path base, String scenarioName) throws IOException, ClassNotFoundException {
            var metadata = DynamicTree.readSerializedMultimap(Path.of(base + ".ssdvar").toFile());
            if (metadata == null) throw new IOException("Missing scenario variables in " + base + ".ssdvar");
            var values = new HashMap<String, Double>();
            metadata.forEach((key, raw) -> {
                String[] parts = raw.split(",", 4);
                if (parts.length < 3) return;
                String name = keys.get(pruned(path(key)) + "/" + parts[0].trim());
                if (name != null) values.put(name, startValue(parts[2].trim()));
            });
            samples.add(new Sample(scenarioName, values));
        }

        private static double startValue(String value) {
            if ("true".equalsIgnoreCase(value)) return 1;
            if ("false".equalsIgnoreCase(value)) return 0;
            try {
                return Double.parseDouble(value);
            } catch (NumberFormatException ex) {
                return Double.NaN;
            }
        }
    }
}
