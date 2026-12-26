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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** A private editing session over the original JSON tree, including fields owned by later versions. */
public final class OperationalScenarios {
    static final String FILE = "operational_scenarios.json";
    private static final String SCENARIOS = "operationalScenarios";
    private static final String COUNTER = "lastScenarioNumber";
    private static final String REQUIREMENTS = "requirements";
    private static final String LAST_REQUIREMENT = "lastRequirementNumber";
    private static final List<String> REVIEW = List.of("status", "reviewedBy", "reviewDate");
    private static final List<String> REQUIREMENT_FIELDS = List.of("name", "type", "verification", "criterion",
            "rationale", "status", "reviewedBy", "reviewDate");
    private static final Pattern SHALL = Pattern.compile("\\bshall\\b", Pattern.CASE_INSENSITIVE);
    private static final List<String> FIELDS = List.of("category", "risk", "purpose", "status", "reviewedBy", "reviewDate", "behaviorTree");
    static final List<String> CONDITIONS = List.of("condition", "value", "parameter", "basis");
    static final List<String> EVENTS = List.of("trigger", "event", "expectedOutput");
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);

    private final Path file;
    private final ObjectNode root;
    private final ArrayNode scenarios;
    private final ArrayNode requirements;
    private BigInteger last;
    private BigInteger lastRequirement;
    private byte[] original;

    public static OperationalScenarios load(Path project) throws IOException {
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
        if (root.has(REQUIREMENTS) && !root.get(REQUIREMENTS).isArray()) {
            throw new IOException("Expected a requirements array.");
        }
        requirements = root.withArray(REQUIREMENTS);
        last = counter(COUNTER, scenarios, "OS-");
        lastRequirement = counter(LAST_REQUIREMENT, requirements, "R");
        for (var item : requirements) {
            checkStrings(item, List.of("id", "text"));
            checkStrings(item, REQUIREMENT_FIELDS);
            if (item.has("scenarios") && !item.get("scenarios").isArray()) {
                throw new IOException("Expected an array of linked scenarios.");
            }
            for (var link : item.path("scenarios")) {
                if (!link.isTextual()) throw new IOException("Expected a scenario ID in requirement links.");
            }
        }
        var trees = new HashSet<String>();
        for (var item : scenarios) {
            String tree = item.path("behaviorTree").asText();
            if (!tree.isBlank() && !trees.add(tree)) throw new IOException("Duplicate behavior tree " + tree + ".");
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
        }
    }

    private BigInteger counter(String field, ArrayNode entries, String prefix) throws IOException {
        if (root.has(field) && !root.get(field).isIntegralNumber()) {
            throw new IOException("Expected an integer for " + field + ".");
        }
        var highest = root.has(field) ? root.get(field).bigIntegerValue().max(BigInteger.ZERO) : BigInteger.ZERO;
        var ids = new HashSet<String>();
        for (var item : entries) {
            String id = item.path("id").asText();
            if (!id.isBlank() && !ids.add(id)) throw new IOException("Duplicate ID " + id + ".");
            if (id.matches(prefix + "[0-9]+")) highest = highest.max(new BigInteger(id.substring(prefix.length())));
        }
        return highest;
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
    void remove(int index) {
        String id = scenarios.remove(index).path("id").asText();
        for (int i = 0; i < requirementCount(); i++) setLinked(i, id, false);
    }

    ObjectNode add() { return append(JSON.createObjectNode()); }

    private ObjectNode append(ObjectNode item) {
        // A missing reference must never silently become a link to a newly created scenario.
        do {
            last = last.add(BigInteger.ONE);
        } while (!requirementIds("OS-" + last).isEmpty());
        item.put("id", "OS-" + last);
        scenarios.add(item);
        return item;
    }

    ObjectNode duplicate(int index) {
        var copy = get(index).deepCopy();
        copy.remove(REVIEW);
        copy.remove("behaviorTree");
        copy.put("name", copy.path("name").asText() + " (copy)");
        return append(copy);
    }

    public List<String> scenarioLabels() {
        var labels = new ArrayList<String>();
        for (var item : scenarios) labels.add(label(item));
        return labels;
    }

    public int treeOwner(String tree) {
        if (!tree.isBlank()) {
            for (int i = 0; i < size(); i++) {
                if (tree.equals(get(i).path("behaviorTree").asText())) return i;
            }
        }
        return -1;
    }

    /** Describe the complete effect of the proposed merge before any file or link is changed. */
    public Optional<String> mergeQuestion(Path folder, String tree, int selected) throws IOException {
        int owner = treeOwner(tree);
        if (owner == selected) return Optional.empty();
        if (selected < 0) {
            return Optional.of("Remove the link between " + tree + " and " + label(get(owner)) + "?");
        }

        var target = get(selected);
        String oldTree = target.path("behaviorTree").asText();
        String move = owner < 0 ? "" : "Move " + tree + " from " + label(get(owner)) + " to " + label(target);
        if (oldTree.isBlank()) return owner < 0 ? Optional.empty() : Optional.of(move + "?");

        long others = DynamicScenarios.scan(file.getParent()).otherUsers(oldTree, folder);
        String action = owner < 0 ? "Replace it with " + tree + "?" : move + " and replace " + oldTree + "?";
        String question = label(target) + " is linked to " + oldTree + ". " + action;
        if (others == 0) return Optional.of(question);
        String loss = others == 1 ? " will lose its link." : " will lose their link.";
        return Optional.of(question + "\n"
                + others + " other dynamic scenario" + (others == 1 ? "" : "s") + " with " + oldTree + loss);
    }

    /** Stage a confirmed transfer without changing the open session if the merge fails. */
    public OperationalScenarios withTree(String tree, int selected) throws IOException {
        if (selected < -1 || selected >= size() || tree.isBlank()) throw new IllegalArgumentException("Invalid tree link.");
        var copy = snapshot();
        int owner = treeOwner(tree);
        if (owner >= 0) copy.get(owner).remove("behaviorTree");
        if (selected >= 0) copy.get(selected).put("behaviorTree", tree);
        copy.validate();
        return copy;
    }

    /** Capture unsaved edits on the event thread before reading scenarios in a worker. */
    OperationalScenarios snapshot() throws IOException {
        var copy = new OperationalScenarios(file, root.deepCopy(), original);
        copy.last = last;
        copy.lastRequirement = lastRequirement;
        return copy;
    }

    int requirementCount() { return requirements.size(); }
    ObjectNode requirement(int index) { return (ObjectNode) requirements.get(index); }
    void removeRequirement(int index) { requirements.remove(index); }

    ObjectNode addRequirement() { return appendRequirement(JSON.createObjectNode()); }

    private ObjectNode appendRequirement(ObjectNode item) {
        lastRequirement = lastRequirement.add(BigInteger.ONE);
        item.put("id", "R" + lastRequirement);
        requirements.add(item);
        return item;
    }

    ObjectNode duplicateRequirement(int index) {
        var copy = requirement(index).deepCopy();
        copy.remove(REVIEW);
        copy.remove("scenarios");
        if (!copy.path("name").asText().isBlank()) copy.put("name", copy.path("name").asText() + " (copy)");
        return appendRequirement(copy);
    }

    static boolean hasShall(String text) { return SHALL.matcher(text).find(); }

    List<String> scenarioIds(int requirement) {
        var ids = new ArrayList<String>();
        for (var link : requirement(requirement).path("scenarios")) ids.add(link.asText());
        return ids;
    }

    List<String> requirementIds(String scenarioId) {
        var ids = new ArrayList<String>();
        for (int i = 0; i < requirementCount(); i++) {
            if (scenarioIds(i).contains(scenarioId)) ids.add(requirement(i).path("id").asText());
        }
        return ids;
    }

    void setLinked(int index, String scenarioId, boolean linked) {
        var item = requirement(index);
        if (linked) {
            if (!scenarioIds(index).contains(scenarioId)) item.withArray("scenarios").add(scenarioId);
        } else if (item.get("scenarios") instanceof ArrayNode links) {
            for (int i = links.size() - 1; i >= 0; i--) {
                if (scenarioId.equals(links.get(i).asText())) links.remove(i);
            }
            if (links.isEmpty()) item.remove("scenarios");
        }
    }

    boolean hasScenario(String id) {
        for (var item : scenarios) if (item.path("id").asText().equals(id)) return true;
        return false;
    }

    static String label(JsonNode item) {
        String name = item.path("name").asText();
        return item.path("id").asText() + (name.isBlank() ? "" : " — " + name);
    }

    String scenarioLabel(String id) {
        for (var item : scenarios) if (item.path("id").asText().equals(id)) return label(item);
        return id + " (not found)";
    }

    List<String> linkedRequirements(String scenarioId) {
        var labels = new ArrayList<String>();
        for (int i = 0; i < requirementCount(); i++) {
            if (scenarioIds(i).contains(scenarioId)) labels.add(label(requirement(i)));
        }
        return labels;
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

    static final class InvalidRequirement extends IllegalArgumentException {
        private final int index;
        InvalidRequirement(int index, String id, String problem) {
            super((id.isBlank() ? "Requirement " + (index + 1) : id) + " — " + problem);
            this.index = index;
        }
        int index() { return index; }
    }

    private void validate() {
        for (int i = 0; i < size(); i++) {
            var item = get(i);
            String id = item.path("id").asText();
            if (id.isBlank()) throw new InvalidScenario(i, id, "ID is required.");
            String tree = item.path("behaviorTree").asText();
            if (!tree.isBlank() && treeOwner(tree) != i) {
                throw new InvalidScenario(i, id, FILE + " has a duplicate behavior tree " + tree + ".");
            }
            if (item.path("name").asText().isBlank()) throw new InvalidScenario(i, id, "Name is required.");
            if (item.path("description").asText().isBlank()) throw new InvalidScenario(i, id, "Description is required.");
            String date = item.path("reviewDate").asText();
            if (!date.isBlank() && !validDate(date)) {
                throw new InvalidScenario(i, id, "Enter a real review date in YYYY-MM-DD format.");
            }
        }
        for (int i = 0; i < requirementCount(); i++) {
            var item = requirement(i);
            String id = item.path("id").asText();
            if (id.isBlank()) throw new InvalidRequirement(i, id, "ID is required.");
            if (item.path("text").asText().isBlank()) {
                throw new InvalidRequirement(i, id, "Requirement text is required.");
            }
            String date = item.path("reviewDate").asText();
            if (!date.isBlank() && !validDate(date)) {
                throw new InvalidRequirement(i, id, "Enter a real review date in YYYY-MM-DD format.");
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
        output.put(LAST_REQUIREMENT, lastRequirement);
        for (var entry : output.get(REQUIREMENTS)) {
            var item = (ObjectNode) entry;
            omitBlank(item, REQUIREMENT_FIELDS);
            if (item.path("scenarios").isEmpty()) item.remove("scenarios");
        }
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

    public boolean changedOnDisk() throws IOException { return !Arrays.equals(original, read(file)); }

    @FunctionalInterface
    interface Replace {
        void move(Path temp, Path target) throws IOException;
    }

    static void replace(Path temp, Path target) throws IOException {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public static void writeAtomically(Path file, byte[] bytes) throws IOException {
        write(file.toAbsolutePath(), bytes, OperationalScenarios::replace);
    }

    static void write(Path file, byte[] bytes, Replace replace) throws IOException {
        Path temp = Files.createTempFile(file.getParent(), "operational_scenarios-", ".tmp");
        try {
            Files.write(temp, bytes);
            replace.move(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public void save(boolean overwrite) throws IOException {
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
