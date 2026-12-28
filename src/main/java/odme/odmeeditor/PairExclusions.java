package odme.odmeeditor;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import odme.sampling.PairwiseCoverage.Pair;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Project coverage settings. An exclusion is never a constraint on the model. */
record PairExclusions(Map<Key, String> reasons, List<String> warnings) {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    record Key(String first, String second) {
        Key {
            if (first.compareTo(second) > 0) {
                String swap = first;
                first = second;
                second = swap;
            }
        }

        static Key of(Pair pair) {
            return new Key(pair.first().path(), pair.second().path());
        }
    }

    static boolean validReason(String reason) {
        return reason != null && !reason.isBlank();
    }

    private static Key key(JsonNode entry) throws IOException {
        String first = entry.path("first").textValue();
        String second = entry.path("second").textValue();
        if (first == null || first.isBlank() || second == null || second.isBlank()) {
            throw new IOException("Expected two parameter paths for each excluded pair in coverage.json.");
        }
        return new Key(first, second);
    }

    static ObjectNode read(Path project) throws IOException {
        Path file = project.resolve("coverage.json");
        if (Files.notExists(file)) return JSON.createObjectNode();
        JsonNode node;
        try {
            node = JSON.readTree(file.toFile());
        } catch (IOException ex) {
            throw new IOException("Cannot read coverage.json: " + ex.getMessage(), ex);
        }
        if (!(node instanceof ObjectNode root) || (root.has("excludedPairs") && !root.get("excludedPairs").isArray())) {
            throw new IOException("Expected a JSON object with an excludedPairs array in coverage.json.");
        }
        return root;
    }

    private static PairExclusions parse(ObjectNode root) throws IOException {
        var reasons = new LinkedHashMap<Key, String>();
        var warnings = new ArrayList<String>();
        for (var entry : root.path("excludedPairs")) {
            var key = key(entry);
            String reason = entry.path("reason").textValue();
            if (!validReason(reason)) {
                warnings.add("Missing reason for " + key.first + " × " + key.second + ". Entry ignored.");
            } else if (reasons.putIfAbsent(key, reason) != null) {
                warnings.add("Duplicate pair " + key.first + " × " + key.second + ". Extra entry ignored.");
            }
        }
        return new PairExclusions(Collections.unmodifiableMap(reasons), List.copyOf(warnings));
    }

    static PairExclusions load(Path project) throws IOException {
        return parse(read(project));
    }

    static PairExclusions exclude(Path project, Key key, String reason) throws IOException {
        return change(project, key, reason, Action.ADD);
    }

    static PairExclusions edit(Path project, Key key, String reason) throws IOException {
        return change(project, key, reason, Action.EDIT);
    }

    static PairExclusions remove(Path project, Key key) throws IOException {
        return change(project, key, null, Action.REMOVE);
    }

    private enum Action { ADD, EDIT, REMOVE }

    private static PairExclusions change(Path project, Key target, String reason, Action action) throws IOException {
        if (action != Action.REMOVE && !validReason(reason)) {
            throw new IllegalArgumentException("A reason is required to exclude a pair.");
        }
        // Re-read before each edit, including when a file changed since the dialog opened.
        ObjectNode root = read(project);
        boolean present = parse(root).reasons.containsKey(target);
        if (action == Action.ADD && present) throw new IllegalArgumentException("This pair is already excluded.");
        if (action != Action.ADD && !present) throw new IllegalArgumentException("This exclusion no longer exists.");

        ArrayNode entries = root.has("excludedPairs") ? (ArrayNode) root.get("excludedPairs")
                : root.putArray("excludedPairs");
        ObjectNode existing = null;
        for (var it = entries.iterator(); it.hasNext();) {
            var entry = it.next();
            if (!key(entry).equals(target)) continue;
            if (action == Action.REMOVE) it.remove();
            else if (existing == null || !validReason(existing.path("reason").textValue())) existing = (ObjectNode) entry;
        }
        if (action != Action.REMOVE) {
            if (existing == null) existing = entries.addObject().put("first", target.first).put("second", target.second);
            existing.put("reason", reason);
        }

        write(project, root);
        return parse(root);
    }

    static void write(Path project, ObjectNode root) throws IOException {
        Path temp = Files.createTempFile(project, "coverage-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), root);
            Files.move(temp, project.resolve("coverage.json"), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
