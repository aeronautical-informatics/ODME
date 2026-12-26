package odme.odmeeditor;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** A private editing session over the original JSON tree, including fields owned by later versions. */
public final class OperationalScenarios {
    static final String FILE = "operational_scenarios.json";
    private static final String SCENARIOS = "operationalScenarios";
    private static final String COUNTER = "lastScenarioNumber";
    private static final List<String> FIELDS = List.of("category", "risk", "purpose", "status", "reviewedBy", "reviewDate");
    static final List<String> CONDITIONS = List.of("condition", "value", "parameter", "basis");
    static final List<String> EVENTS = List.of("trigger", "event", "expectedOutput");
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    private final Path file;
    private final ObjectNode root;
    private final ArrayNode scenarios;
    private BigInteger last;
    private byte[] original;

    static OperationalScenarios load(Path project) throws IOException {
        var file = project.resolve(FILE);
        try {
            byte[] bytes = read(file);
            if (bytes == null) {
                var empty = JSON.createObjectNode();
                empty.putArray(SCENARIOS);
                return new OperationalScenarios(file, empty, null);
            }
            if (!(JSON.readTree(bytes) instanceof ObjectNode root) || !root.path(SCENARIOS).isArray()) {
                throw new IOException("Expected an object with an operationalScenarios array.");
            }
            return new OperationalScenarios(file, root, bytes);
        } catch (IOException ex) {
            throw new IOException("Cannot read " + FILE + ". " + ex.getMessage(), ex);
        }
    }

    private OperationalScenarios(Path file, ObjectNode root, byte[] original) throws IOException {
        this.file = file;
        this.root = root;
        this.original = original;
        scenarios = (ArrayNode) root.get(SCENARIOS);
        if (root.has(COUNTER) && !root.get(COUNTER).isIntegralNumber()) {
            throw new IOException("Expected an integer for " + COUNTER + ".");
        }
        last = root.has(COUNTER) ? root.get(COUNTER).bigIntegerValue().max(BigInteger.ZERO) : BigInteger.ZERO;
        var ids = new HashSet<String>();
        for (var item : scenarios) {
            checkStrings(item, List.of("id", "name", "description"));
            checkStrings(item, FIELDS);
            checkRows(item, "startConditions", CONDITIONS);
            checkRows(item, "events", EVENTS);
            if (item.has("startOutsideOdd")) {
                var outside = item.get("startOutsideOdd");
                checkStrings(outside, List.of("reason"));
                if (outside.has("intended") && !outside.get("intended").isBoolean()) {
                    throw new IOException("Expected true or false for startOutsideOdd.intended.");
                }
            }
            String id = item.path("id").asText();
            if (!id.isBlank() && !ids.add(id)) throw new IOException("Duplicate ID " + id + ".");
            if (id.matches("OS-[0-9]+")) last = last.max(new BigInteger(id.substring(3)));
        }
    }

    private static void checkStrings(JsonNode item, List<String> fields) throws IOException {
        if (!item.isObject()) throw new IOException("Expected a JSON object.");
        for (String field : fields) {
            if (item.has(field) && !item.get(field).isTextual()) throw new IOException("Expected text for " + field + ".");
        }
    }

    private static void checkRows(JsonNode item, String key, List<String> fields) throws IOException {
        if (!item.has(key)) return;
        if (!item.get(key).isArray()) throw new IOException("Expected an array for " + key + ".");
        for (var row : item.get(key)) checkStrings(row, fields);
    }

    int size() { return scenarios.size(); }
    ObjectNode get(int index) { return (ObjectNode) scenarios.get(index); }
    void remove(int index) { scenarios.remove(index); }

    ObjectNode add() { return append(JSON.createObjectNode()); }

    private ObjectNode append(ObjectNode item) {
        last = last.add(BigInteger.ONE);
        item.put("id", "OS-" + last);
        scenarios.add(item);
        return item;
    }

    ObjectNode duplicate(int index) {
        var copy = get(index).deepCopy();
        copy.remove(List.of("status", "reviewedBy", "reviewDate"));
        copy.put("name", copy.path("name").asText() + " (copy)");
        return append(copy);
    }

    static void move(ArrayNode rows, int from, int to) {
        rows.insert(to, rows.remove(from));
    }

    static final class InvalidScenario extends IllegalArgumentException {
        private final int index;
        InvalidScenario(int index, String id, String problem) {
            super((id.isBlank() ? "Scenario " + (index + 1) : id) + " — " + problem);
            this.index = index;
        }
        int index() { return index; }
    }

    private void validate() {
        for (int i = 0; i < size(); i++) {
            var item = get(i);
            String id = item.path("id").asText();
            if (id.isBlank()) throw new InvalidScenario(i, id, "ID is required.");
            if (item.path("name").asText().isBlank()) throw new InvalidScenario(i, id, "Name is required.");
            if (item.path("description").asText().isBlank()) throw new InvalidScenario(i, id, "Description is required.");
            String date = item.path("reviewDate").asText();
            if (!date.isBlank() && !validDate(date)) {
                throw new InvalidScenario(i, id, "Enter a real review date in YYYY-MM-DD format.");
            }
        }
    }

    private static boolean validDate(String date) {
        if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return false;
        try {
            return LocalDate.parse(date).getYear() > 0;
        } catch (DateTimeParseException ex) {
            return false;
        }
    }

    private static void omitBlank(ObjectNode item, List<String> fields) {
        for (String key : fields) if (item.path(key).asText().isBlank()) item.remove(key);
    }

    private static void cleanRows(ObjectNode item, String field, List<String> keys) {
        if (!(item.get(field) instanceof ArrayNode rows)) return;
        for (int i = rows.size() - 1; i >= 0; i--) {
            var row = (ObjectNode) rows.get(i);
            omitBlank(row, keys);
            if (row.isEmpty()) rows.remove(i);
        }
        if (rows.isEmpty()) item.remove(field);
    }

    private byte[] encoded() throws IOException {
        var output = root.deepCopy();
        output.put(COUNTER, last);
        for (var entry : output.get(SCENARIOS)) {
            var item = (ObjectNode) entry;
            omitBlank(item, FIELDS);
            cleanRows(item, "startConditions", CONDITIONS);
            cleanRows(item, "events", EVENTS);
            if (item.get("startOutsideOdd") instanceof ObjectNode outside) {
                if (!outside.path("intended").asBoolean()) {
                    outside.remove(List.of("intended", "reason"));
                } else {
                    omitBlank(outside, List.of("reason"));
                }
                if (outside.isEmpty()) item.remove("startOutsideOdd");
            }
        }
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(output);
    }

    private static byte[] read(Path path) throws IOException {
        try {
            return Files.readAllBytes(path);
        } catch (NoSuchFileException missing) {
            return null;
        }
    }

    static final class Conflict extends IOException {
        Conflict() { super(FILE + " changed on disk. Overwrite the changes?"); }
    }

    boolean changedOnDisk() throws IOException { return !Arrays.equals(original, read(file)); }

    @FunctionalInterface
    interface Replace {
        void move(Path temp, Path target) throws IOException;
    }

    private static void replace(Path temp, Path target) throws IOException {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void write(Path file, byte[] bytes, Replace replace) throws IOException {
        Path temp = Files.createTempFile(file.getParent(), "operational_scenarios-", ".tmp");
        try {
            Files.write(temp, bytes);
            replace.move(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void save(boolean overwrite) throws IOException {
        save(overwrite, OperationalScenarios::replace);
    }

    void save(boolean overwrite, Replace replace) throws IOException {
        validate();
        var bytes = encoded();
        write(file, bytes, (temp, target) -> {
            if (!overwrite && changedOnDisk()) throw new Conflict();
            replace.move(temp, target);
        });
        original = bytes;
    }

    public static void copyForSaveAs(Path source, Path destination) throws IOException {
        if (source.toAbsolutePath().normalize().equals(destination.toAbsolutePath().normalize())) return;
        byte[] bytes = read(source.resolve(FILE));
        if (bytes != null) write(destination.resolve(FILE), bytes, OperationalScenarios::replace);
    }
}
