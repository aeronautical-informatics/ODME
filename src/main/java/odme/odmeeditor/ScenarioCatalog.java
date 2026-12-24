package odme.odmeeditor;

import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Keeps the original JSON wrappers and edits only the fields owned by the manager. */
final class ScenarioCatalog {
    private final Path file;
    private final JSONArray entries;
    // A catalog is loaded afresh for each dialog. Avoid rescanning every folder on each keystroke.
    private final Map<String, Boolean> behaviorTrees = new HashMap<>();

    private ScenarioCatalog(Path file, JSONArray entries) {
        this.file = file;
        this.entries = entries;
    }

    static ScenarioCatalog load(Path project) throws IOException {
        Path file = project.resolve("scenarios.json");
        if (Files.notExists(file)) {
            return new ScenarioCatalog(file, new JSONArray());
        }
        try (FileReader reader = new FileReader(file.toFile())) {
            if (new JSONParser().parse(reader) instanceof JSONArray entries) {
                return new ScenarioCatalog(file, entries);
            }
            throw new IOException("Expected an array in " + file);
        } catch (ParseException ex) {
            throw new IOException("Cannot read " + file + ": " + ex.getMessage(), ex);
        }
    }

    void save() throws IOException {
        try (FileWriter writer = new FileWriter(file.toFile())) {
            entries.writeJSONString(writer);
        }
    }

    record Scenario(JSONObject data) {
        private String text(String key) {
            return Objects.toString(data.get(key), "");
        }

        String name() { return text("name"); }
        String risk() { return text("risk"); }
        String remarks() { return text("remarks"); }
        String seed() { return text("seed"); }
        String dataset() { return text("dataset"); }

        String combination() {
            String value = text("combination");
            return value.isBlank() ? parseCombination(remarks()) : value;
        }

        @SuppressWarnings("unchecked")
        void assign(String dataset) {
            if (!"InitScenario".equals(name())) {
                data.put("dataset", dataset);
            }
        }
    }

    static String parseCombination(String remarks) {
        String marker = "specialization combination: ";
        int start = remarks.indexOf(marker);
        if (start < 0) {
            return "";
        }
        String rest = remarks.substring(start + marker.length());
        return rest.split(" Variable sample| Cartesian variable combination| Skipped constraints:", 2)[0].trim();
    }

    private static Scenario unwrap(JSONObject entry) {
        return new Scenario(entry.get("scenario") instanceof JSONObject nested ? nested : entry);
    }

    List<Scenario> scenarios() {
        List<Scenario> result = new ArrayList<>();
        for (Object entry : entries) {
            if (entry instanceof JSONObject object) {
                result.add(unwrap(object));
            }
        }
        return result;
    }

    Set<String> names() {
        Set<String> result = new LinkedHashSet<>();
        for (Scenario scenario : scenarios()) {
            result.add(scenario.name());
        }
        return result;
    }

    boolean hasBehaviorTree(String name) {
        return behaviorTrees.computeIfAbsent(name,
                key -> Files.isRegularFile(file.resolveSibling(key).resolve("OutputBehaviourxml.xml")));
    }

    @SuppressWarnings("unchecked")
    void append(String name, String remarks, String combination, Long seed) {
        JSONObject data = new JSONObject();
        data.put("name", name);
        data.put("risk", "");
        data.put("remarks", remarks);
        data.put("combination", combination);
        if (seed != null) {
            data.put("seed", seed.toString());
        }
        JSONObject wrapper = new JSONObject();
        wrapper.put("scenario", data);
        entries.add(wrapper);
    }

    @SuppressWarnings("unchecked")
    void edit(String name, String risk, String remarks) {
        for (Scenario scenario : scenarios()) {
            if (scenario.name().equals(name)) {
                if (!risk.equals(scenario.risk())) {
                    scenario.data().put("risk", risk);
                }
                if (!remarks.equals(scenario.remarks())) {
                    scenario.data().put("remarks", remarks);
                }
                return;
            }
        }
    }

    @SuppressWarnings("unchecked")
    void delete(Set<String> names) {
        entries.removeIf(entry -> entry instanceof JSONObject object && names.contains(unwrap(object).name()));
    }
}
