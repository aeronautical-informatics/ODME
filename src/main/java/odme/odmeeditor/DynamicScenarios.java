package odme.odmeeditor;

import behaviourtreetograph.BehaviourXmlWorkflow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Snapshot of dynamic scenario folders. Scanning and update planning run off the event thread. */
final class DynamicScenarios {
    private static final String TREE = "OutputBehaviourxml.xml";
    private static final String MERGED = "MergedXMLforxsd.xml";
    record Entry(Path folder, String tree, String dataset) {
        String name() { return folder.getFileName().toString(); }
    }
    private final List<Entry> brokenTrees = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Map<String, Integer>> counts = new TreeMap<>();
    private final List<String> unreadable = new ArrayList<>();

    static DynamicScenarios scan(Path project) throws IOException {
        var result = new DynamicScenarios();
        var datasets = new HashMap<String, String>();
        try {
            for (var item : ScenarioCatalog.load(project).scenarios()) datasets.put(item.name(), item.dataset());
        } catch (IOException ex) {
            result.unreadable.add("scenarios.json — " + ex.getMessage());
        }
        return result.scanFolders(project, datasets);
    }

    static DynamicScenarios scan(Path project, ScenarioCatalog catalog) throws IOException {
        var datasets = new HashMap<String, String>();
        for (var item : catalog.scenarios()) datasets.put(item.name(), item.dataset());
        return new DynamicScenarios().scanFolders(project, datasets);
    }

    private DynamicScenarios scanFolders(Path project, Map<String, String> datasets) throws IOException {
        // Only inspect physical project children, never resolve a folder path supplied by the catalog.
        try (var folders = Files.list(project)) {
            for (var folder : folders.sorted().toList()) {
                String dataset = datasets.getOrDefault(folder.getFileName().toString(), "");
                try {
                    if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) continue;
                    var file = folder.resolve(TREE);
                    if (Files.notExists(file) || Files.isSymbolicLink(file)) continue;
                    String tree = BehaviourXmlWorkflow.readTreeName(file);
                    entries.add(new Entry(folder, tree, dataset));
                    counts.computeIfAbsent(tree, key -> new TreeMap<>())
                            .merge(dataset.isBlank() ? "Unassigned" : dataset, 1, Integer::sum);
                } catch (Exception ex) {
                    brokenTrees.add(new Entry(folder, "", dataset));
                    unreadable.add(folder.getFileName() + "/" + TREE + " — " + ex.getMessage());
                }
            }
        }
        return this;
    }

    List<Entry> traceEntries() {
        return java.util.stream.Stream.concat(entries.stream(), brokenTrees.stream())
                .filter(entry -> !"InitScenario".equals(entry.name())).toList();
    }

    Set<String> names() { return counts.keySet(); }

    long otherUsers(String tree, Path currentFolder) {
        Path current = currentFolder.toAbsolutePath().normalize();
        return entries.stream().filter(entry -> entry.tree().equals(tree))
                .filter(entry -> !entry.folder().toAbsolutePath().normalize().equals(current)).count();
    }

    String summary(String tree) {
        var datasets = counts.get(tree);
        if (datasets == null) return tree.isBlank() ? "" : "0 dynamic scenarios";
        int total = datasets.values().stream().mapToInt(Integer::intValue).sum();
        return total + (total == 1 ? " dynamic scenario: " : " dynamic scenarios: ")
                + datasets.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder()))
                .map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
    }

    Plan plan(OperationalScenarios data) throws IOException {
        if (data.changedOnDisk()) throw new IOException("Operational scenarios changed on disk. Reopen the editor.");
        var changes = new ArrayList<Change>();
        var failures = new ArrayList<>(unreadable);
        int linked = 0;
        int unmerged = 0;
        for (var entry : entries) {
            var file = entry.folder().resolve(MERGED);
            if (data.treeOwner(entry.tree()) >= 0) linked++;
            try {
                if (Files.notExists(file)) {
                    unmerged++;
                    continue;
                }
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Expected a regular file.");
                byte[] original = Files.readAllBytes(file);
                var document = BehaviourXmlWorkflow.parse(original);
                var entity = document.getDocumentElement();
                if (!"entity".equals(entity.getTagName())) throw new IOException("Expected an entity root.");
                if (OperationalScenarioXml.replaceLinked(entity, data, entry.tree())) {
                    changes.add(new Change(file, entry.tree(), original, BehaviourXmlWorkflow.encode(document)));
                }
            } catch (Exception ex) {
                failures.add(failure(file, ex));
            }
        }
        return new Plan(data, entries.size(), linked, unmerged, changes, failures);
    }

    private static String failure(Path file, Exception ex) {
        return file.getParent().getFileName() + "/" + file.getFileName() + " — " + ex.getMessage();
    }

    record Change(Path file, String tree, byte[] original, byte[] updated) {}

    record Plan(OperationalScenarios data, int total, int linked, int unmerged,
                List<Change> changes, List<String> failures) {
        List<String> apply() throws IOException {
            return apply(OperationalScenarios::replace);
        }

        List<String> apply(OperationalScenarios.Replace replace) throws IOException {
            if (data.changedOnDisk()) throw new IOException("Operational scenarios changed on disk. Reopen the editor.");
            var errors = new ArrayList<>(failures);
            for (var change : changes) {
                Path file = change.file();
                try {
                    if (!change.tree().equals(BehaviourXmlWorkflow.readTreeName(file.resolveSibling(TREE)))) {
                        throw new IOException("The behavior tree changed after preview.");
                    }
                    OperationalScenarios.write(file, change.updated(), (temp, target) -> {
                        if (!Arrays.equals(change.original(), Files.readAllBytes(target))) {
                            throw new IOException("The merged file changed after preview.");
                        }
                        replace.move(temp, target);
                    });
                } catch (Exception ex) {
                    errors.add(failure(file, ex));
                }
            }
            return errors;
        }
    }
}
