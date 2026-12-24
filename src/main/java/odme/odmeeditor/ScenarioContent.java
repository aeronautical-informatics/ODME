package odme.odmeeditor;

import com.google.common.collect.Multimap;
import odme.odmeeditor.DatasetReport.Failure;
import odme.odmeeditor.DatasetReport.Scenario;

import javax.swing.tree.TreePath;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Value-based keys avoid comparing serialized tree nodes by object identity. */
final class ScenarioContent {
    private record Variable(List<String> path, String value) {}
    private record Content(List<String> combination, Map<Variable, Integer> variables) {}
    private record Scan(Map<Variable, Integer> variables, String problem) {}

    private ScenarioContent() {}

    static boolean validName(String name) {
        try {
            return !name.isBlank() && !name.equals(".") && !name.equals("..")
                    && Path.of(name).getRoot() == null && name.equals(Path.of(name).getFileName().toString());
        } catch (InvalidPathException ex) {
            return false;
        }
    }

    static List<Failure> compare(Path project, List<Scenario> scenarios) {
        Map<String, Scan> scans = new HashMap<>();
        Map<Content, List<Scenario>> groups = new HashMap<>();
        Map<Scenario, String> problems = new HashMap<>();
        for (var scenario : scenarios) {
            Scan scan = scans.computeIfAbsent(scenario.name(), name -> read(project, name));
            if (scan.problem() != null) {
                problems.put(scenario, scan.problem());
            } else if (!scenario.dataset().isEmpty()) {
                Content key = new Content(scenario.elements(), scan.variables());
                groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(scenario);
            }
        }
        // Group once instead of comparing every possible pair of files.
        for (var matches : groups.values()) {
            if (matches.size() < 2) {
                continue;
            }
            Scenario first = matches.get(0);
            var other = matches.stream().filter(s -> !s.dataset().equals(first.dataset())).findFirst();
            if (other.isPresent()) {
                for (Scenario scenario : matches) {
                    var peer = scenario.dataset().equals(first.dataset()) ? other.get() : first;
                    problems.put(scenario, "Same content as " + peer.name() + " in " + peer.dataset());
                }
            }
        }
        return scenarios.stream().filter(problems::containsKey)
                .map(s -> new Failure(s.name(), problems.get(s))).distinct().toList();
    }

    private static Scan read(Path project, String name) {
        if (!validName(name)) {
            return new Scan(null, "Invalid scenario folder name");
        }
        Path folder = project.resolve(name);
        String filename = project.getFileName() + ".ssdvar";
        Path file = folder.resolve(filename);
        try {
            if (!Files.isDirectory(folder)) {
                return new Scan(null, "Missing or unreadable scenario folder");
            }
            if (!Files.isRegularFile(file)) {
                return new Scan(null, "Missing or unreadable " + filename);
            }
            try (var input = new ObjectInputStream(Files.newInputStream(file))) {
                input.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                        "maxdepth=512;maxarray=1000000;java.lang.Object;java.lang.String;java.util.Vector;"
                        + "javax.swing.tree.TreePath;javax.swing.tree.DefaultMutableTreeNode;"
                        + "com.google.common.collect.*;!*"));
                if (!(input.readObject() instanceof Multimap<?, ?> variables)) {
                    throw new IOException("Expected a variable multimap");
                }
                Map<Variable, Integer> counts = new HashMap<>();
                for (var entry : variables.entries()) {
                    if (!(entry.getKey() instanceof TreePath path) || !(entry.getValue() instanceof String value)) {
                        throw new IOException("Invalid variable entry");
                    }
                    var labels = Arrays.stream(path.getPath()).map(Object::toString).toList();
                    counts.merge(new Variable(labels, value), 1, Integer::sum);
                }
                return new Scan(counts, null);
            }
        } catch (IOException | ClassNotFoundException | RuntimeException ex) {
            String cause = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            return new Scan(null, "Cannot read " + filename + ": " + cause);
        }
    }
}
