package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import odme.core.EditorContext;
import odme.sampling.CurrentModelScenarioBuilder;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.swing.tree.TreePath;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AutomaticScenarioGenerationPrunedConstraintTest {
    @TempDir Path directory;
    private static final String SHARED = "@vis > 2";
    private static final String ONLY_A = "@a_speed < 5";
    private static final String CROSS = "@a_speed + @b_alt > 1";

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void keepsApplicableConstraintsAndDropsWholePrunedConstraintsInBothModes(boolean cartesian) throws Exception {
        withProject(List.of(SHARED, ONLY_A, CROSS), (variables, constraints) -> {
            var result = generate(cartesian);
            assertEquals(3, result.droppedConstraints().size());
            var onlyADropped = result.droppedConstraints().stream()
                    .filter(report -> report.constraint().equals(ONLY_A)).toList();
            assertEquals(1, onlyADropped.size());
            assertEquals(List.of("a_speed"), onlyADropped.get(0).missingReferences());
            assertTrue(onlyADropped.get(0).combination().contains("ModeSpec=B"));
            var crossDropped = result.droppedConstraints().stream()
                    .filter(report -> report.constraint().equals(CROSS)).toList();
            assertEquals(2, crossDropped.size());
            assertEquals(List.of("b_alt"), crossDropped.get(0).missingReferences());
            assertEquals(List.of("a_speed"), crossDropped.get(1).missingReferences());
            assertTrue(result.droppedConstraints().stream().noneMatch(report -> report.constraint().equals(SHARED)));

            int aRows = 0;
            int bRows = 0;
            Map<String, String> remarks = catalogRemarks();
            for (String name : result.createdScenarioNames()) {
                Map<String, Double> values = sampleValues(name);
                assertTrue(values.get("vis") > 2);
                var savedConstraints = readMap(project().resolve(name).resolve("Demo.ssdcon"));
                assertTrue(savedConstraints.containsValue(SHARED));
                assertFalse(savedConstraints.containsValue(CROSS));
                assertTrue(remarks.get(name).contains("Skipped constraints:"));
                if (values.containsKey("a_speed")) {
                    aRows++;
                    assertTrue(values.get("a_speed") < 5);
                    assertTrue(savedConstraints.containsValue(ONLY_A));
                } else {
                    bRows++;
                    assertFalse(savedConstraints.containsValue(ONLY_A));
                    assertTrue(remarks.get(name).contains(ONLY_A + " (missing @a_speed)"));
                }
            }
            assertEquals(cartesian ? 2 : 8, aRows);
            assertEquals(cartesian ? 6 : 8, bRows);
            assertTrue(successMessage(result).contains("2 constraint(s) skipped in 2 combination(s)"));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void typoFailsBeforeAnyScenarioDirectoryOrCatalogIsWritten(boolean cartesian) throws Exception {
        withProject(List.of(SHARED, "@a_sped < 5"), (variables, constraints) -> {
            var error = assertThrows(IllegalStateException.class, () -> generate(cartesian));
            assertTrue(error.getMessage().contains("a_sped"));
            assertTrue(error.getMessage().contains("@a_sped < 5"));
            assertNoScenariosWritten();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void typoOnLaterOptionIsAlsoCheckedBeforeFirstCombination(boolean cartesian) throws Exception {
        withProject(List.of(SHARED), (variables, constraints) -> {
            constraints.put(path("ModeSpec", "B"), "@a_speed + @missing > 1");
            writeMap("Demo.ssdcon", constraints);
            var error = assertThrows(IllegalStateException.class, () -> generate(cartesian));
            assertTrue(error.getMessage().contains("@missing"));
            assertTrue(error.getMessage().contains("@a_speed + @missing > 1"));
            assertNoScenariosWritten();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sameNameInMutuallyExclusiveOptionsIsAllowed(boolean cartesian) throws Exception {
        withProject(List.of("@speed < 5", SHARED), (variables, constraints) -> {
            variables.put(path("ModeSpec", "A"), "speed,int,0,0,10");
            variables.put(path("ModeSpec", "B"), "speed,int,0,0,10");
            writeMap("Demo.ssdvar", variables);
            var result = generate(cartesian);
            assertTrue(result.droppedConstraints().isEmpty());
            assertFalse(result.createdScenarioNames().isEmpty());
            for (String name : result.createdScenarioNames()) {
                assertTrue(sampleValues(name).get("speed") < 5);
                assertTrue(sampleValues(name).get("vis") > 2);
            }
            assertThrows(IllegalStateException.class,
                    () -> new CurrentModelScenarioBuilder().buildFromMetadata(variables, constraints));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ambiguityWithinOnePesStillFails(boolean cartesian) throws Exception {
        withProject(List.of(SHARED), (variables, constraints) -> {
            variables.put(path("ModeSpec", "A"), "vis,int,0,0,10");
            writeMap("Demo.ssdvar", variables);
            var error = assertThrows(IllegalStateException.class, () -> generate(cartesian));
            assertTrue(error.getMessage().contains("ambiguous"));
            assertTrue(error.getMessage().contains(SHARED));
            assertNoScenariosWritten();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"@A@a_speed < 5", "@A_a_speed < 5"})
    void pathAliasesUseTheSameMatchingForFullModelAndPes(String expression) throws Exception {
        withProject(List.of(expression, "@Shared@vis > 2"), (variables, constraints) -> {
            var result = generate(false);
            assertEquals(1, result.droppedConstraints().size());
            assertEquals(expression, result.droppedConstraints().get(0).constraint());
            assertEquals(16, result.createdCount());
        });
    }

    @Test
    void successMessageDeduplicatesAndLimitsDetailsAndOldConstructorsStillWork() throws Exception {
        List<AutomaticScenarioGeneration.DroppedConstraint> reports = new ArrayList<>();
        for (int index = 0; index < 13; index++) {
            for (String combination : List.of("A", "B")) {
                reports.add(new AutomaticScenarioGeneration.DroppedConstraint(combination,
                        "@missing" + index + " > 0", List.of("missing" + index)));
            }
        }
        var result = new AutomaticScenarioGeneration.GenerationResult("Demo", 2, 8, List.of(), 42L, reports);
        String message = successMessage(result);
        assertTrue(message.contains("13 constraint(s) skipped in 2 combination(s)"));
        assertEquals(10, message.lines().filter(line -> line.contains(" — missing ")).count());
        assertTrue(message.contains("…and 3 more"));
        assertTrue(new AutomaticScenarioGeneration.GenerationResult("Demo", 2, 8, List.of())
                .droppedConstraints().isEmpty());
        assertTrue(new AutomaticScenarioGeneration.GenerationResult("Demo", 2, 8, List.of(), 42L)
                .droppedConstraints().isEmpty());
    }

    private AutomaticScenarioGeneration.GenerationResult generate(boolean cartesian) throws Exception {
        return cartesian ? AutomaticScenarioGeneration.generateCartesian("Product", 3)
                : AutomaticScenarioGeneration.generateAll("Lhs", 8, 42L);
    }

    private String successMessage(AutomaticScenarioGeneration.GenerationResult result) throws Exception {
        var method = ScenarioList.class.getDeclaredMethod("buildSuccessMessage",
                AutomaticScenarioGeneration.GenerationResult.class);
        method.setAccessible(true);
        return (String) method.invoke(new ScenarioList(), result);
    }

    private Map<String, Double> sampleValues(String scenario) throws Exception {
        Map<String, Double> values = new LinkedHashMap<>();
        for (String raw : readMap(project().resolve(scenario).resolve("Demo.ssdvar")).values()) {
            String[] fields = raw.split(",");
            values.put(fields[0], Double.valueOf(fields[2]));
        }
        return values;
    }

    private Map<String, String> catalogRemarks() throws Exception {
        Map<String, String> remarks = new LinkedHashMap<>();
        JSONArray catalog = (JSONArray) new JSONParser().parse(Files.readString(project().resolve("scenarios.json")));
        for (Object item : catalog) {
            JSONObject scenario = (JSONObject) ((JSONObject) item).get("scenario");
            remarks.put((String) scenario.get("name"), (String) scenario.get("remarks"));
        }
        return remarks;
    }

    private void assertNoScenariosWritten() throws Exception {
        try (var files = Files.list(project())) {
            assertTrue(files.noneMatch(Files::isDirectory));
        }
        assertFalse(Files.exists(project().resolve("scenarios.json")));
    }

    @SuppressWarnings("unchecked")
    private Multimap<TreePath, String> readMap(Path file) throws Exception {
        try (var input = new ObjectInputStream(Files.newInputStream(file))) {
            return (Multimap<TreePath, String>) input.readObject();
        }
    }

    private Path project() { return directory.resolve("Demo"); }

    private TreePath path(String... suffix) {
        List<String> parts = new ArrayList<>(List.of("Scenario", "RootDec"));
        parts.addAll(List.of(suffix));
        return new TreePath(parts.toArray());
    }

    private void writeMap(String name, Object data) throws Exception {
        try (var output = new ObjectOutputStream(Files.newOutputStream(project().resolve(name)))) {
            output.writeObject(data);
        }
    }

    private void withProject(List<String> expressions, CheckedAction action) throws Exception {
        Files.createDirectories(project());
        Files.writeString(project().resolve("Demo.xml"), "<Scenario><RootDec><ModeSpec><A> </A><B> </B>"
                + "</ModeSpec><Shared> </Shared></RootDec></Scenario>");
        Multimap<TreePath, String> variables = ArrayListMultimap.create();
        variables.put(path("ModeSpec", "A"), "a_speed,int,0,0,10");
        variables.put(path("ModeSpec", "B"), "b_alt,int,0,0,100");
        variables.put(path("Shared"), "vis,int,0,0,10");
        Multimap<TreePath, String> constraints = ArrayListMultimap.create();
        constraints.putAll(path(), expressions);
        writeMap("Demo.ssdvar", variables);
        writeMap("Demo.ssdcon", constraints);
        EditorContext context = EditorContext.getInstance();
        String oldLocation = context.getFileLocation();
        String oldProject = context.getProjName();
        String oldMode = context.getToolMode();
        try {
            context.setFileLocation(directory.toString());
            context.setProjName("Demo");
            context.setToolMode("ses");
            action.run(variables, constraints);
        } finally {
            context.setFileLocation(oldLocation);
            context.setProjName(oldProject);
            context.setToolMode(oldMode);
        }
    }

    private interface CheckedAction {
        void run(Multimap<TreePath, String> variables, Multimap<TreePath, String> constraints) throws Exception;
    }
}
