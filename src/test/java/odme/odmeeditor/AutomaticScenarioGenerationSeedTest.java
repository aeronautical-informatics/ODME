package odme.odmeeditor;

import com.google.common.collect.ArrayListMultimap;
import odme.core.EditorContext;
import odme.sampling.Fallback;
import odme.sampling.SamplingOptions;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.tree.TreePath;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomaticScenarioGenerationSeedTest {
    @TempDir
    Path directory;

    @ParameterizedTest
    @EnumSource(Fallback.class)
    void sameSeedProducesIdenticalScenarioFilesAcrossProjects(Fallback fallback) throws Exception {
        compareSeededProjects(fallback, replay -> {});
    }

    @Test
    void pairExclusionsDoNotChangeAnyGeneratedBytes() throws Exception {
        compareSeededProjects(Fallback.RESAMPLE, replay -> PairExclusions.exclude(replay,
                new PairExclusions.Key("Scenario/ModeSpec", "Scenario/Speed"), "Not relevant"));
    }

    @Test
    void saveAsCopiesOperationalScenariosWithoutChangingGeneratedBytes() throws Exception {
        compareSeededProjects(Fallback.RESAMPLE, replay -> {
            var source = Files.createDirectory(directory.resolve("source"));
            OperationalScenarios.copyForSaveAs(source, replay);
            Path copy = replay.resolve("operational_scenarios.json");
            assertTrue(Files.notExists(copy));
            var descriptions = OperationalScenarios.load(source);
            descriptions.add().put("name", "Cloud break-out").put("description", "Runway appears.");
            descriptions.save(false);
            OperationalScenarios.copyForSaveAs(source, replay);
            assertArrayEquals(Files.readAllBytes(source.resolve("operational_scenarios.json")), Files.readAllBytes(copy));
        });
    }

    @Test
    void linkedRequirementsDoNotChangeAnyGeneratedBytes() throws Exception {
        compareSeededProjects(Fallback.RESAMPLE, replay -> {
            var data = OperationalScenarios.load(replay);
            data.add().put("name", "Approach").put("description", "Cloud break-out");
            data.addRequirement().put("text", "The function shall report runway visibility.");
            data.setLinked(0, "OS-1", true);
            data.save(false);
        });
    }

    @Test
    void linkedBehaviorTreesDoNotChangeAnyGeneratedBytes() throws Exception {
        compareSeededProjects(Fallback.RESAMPLE, replay -> {
            var data = OperationalScenarios.load(replay);
            data.add().put("name", "Approach").put("description", "Cloud break-out").put("behaviorTree", "B2");
            data.addRequirement().put("text", "The function shall report runway visibility.");
            data.setLinked(0, "OS-1", true);
            data.save(false);
        });
    }

    @FunctionalInterface
    private interface ReplaySetup {
        void prepare(Path replay) throws Exception;
    }

    private void compareSeededProjects(Fallback fallback, ReplaySetup setup) throws Exception {
        SamplingOptions options = new SamplingOptions(fallback, 200);
        Path first = createProject("first");
        Path replay = createProject("replay");
        setup.prepare(replay);
        EditorContext context = EditorContext.getInstance();
        String oldLocation = context.getFileLocation();
        String oldProject = context.getProjName();
        String oldMode = context.getToolMode();
        try {
            context.setProjName("Demo");
            context.setToolMode("ses");
            context.setFileLocation(first.getParent().toString());
            var expected = AutomaticScenarioGeneration.generateAll("Seeded", 3, 123L, options);
            context.setFileLocation(replay.getParent().toString());
            var actual = AutomaticScenarioGeneration.generateAll("Seeded", 3, 123L, options);

            assertEquals(123L, expected.seed());
            assertEquals(fallback == Fallback.SKIP ? 5 : 6, expected.createdCount());
            assertEquals(expected.shortfalls(), actual.shortfalls());
            assertArrayEquals(Files.readAllBytes(first.resolve("scenarios.json")),
                    Files.readAllBytes(replay.resolve("scenarios.json")));
            assertEquals(expected.createdScenarioNames(), actual.createdScenarioNames());
            for (String scenario : expected.createdScenarioNames()) {
                try (var files = Files.list(first.resolve(scenario))) {
                    for (Path file : files.toList()) {
                        assertArrayEquals(Files.readAllBytes(file),
                                Files.readAllBytes(replay.resolve(scenario).resolve(file.getFileName())),
                                scenario + "/" + file.getFileName());
                    }
                }
            }
        } finally {
            context.setFileLocation(oldLocation);
            context.setProjName(oldProject);
            context.setToolMode(oldMode);
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 42)
    void recordsActualSeedAndCombination(Long seed) throws Exception {
        checkCatalog(seed, false);
    }

    @Test
    void cartesianRecordsCombinationWithoutSeed() throws Exception {
        checkCatalog(null, true);
    }

    private void checkCatalog(Long seed, boolean cartesian) throws Exception {
        Path project = createProject("catalog");
        EditorContext context = EditorContext.getInstance();
        String oldLocation = context.getFileLocation();
        String oldProject = context.getProjName();
        String oldMode = context.getToolMode();
        try {
            context.setProjName("Demo");
            context.setToolMode("ses");
            context.setFileLocation(project.getParent().toString());
            var result = cartesian ? AutomaticScenarioGeneration.generateCartesian("Run", 2)
                    : AutomaticScenarioGeneration.generateAll("Run", 2, seed);
            var records = (JSONArray) new JSONParser()
                    .parse(Files.readString(project.resolve("scenarios.json")));
            assertEquals(result.createdCount(), records.size());
            if (seed != null) {
                assertEquals(seed, result.seed());
                assertMainFolderBytes(project, result.createdScenarioNames());
            }
            assertTrue(records.size() >= 2);
            for (int i = 0; i < records.size(); i++) {
                var wrapper = (JSONObject) records.get(i);
                var scenario = (JSONObject) wrapper.get("scenario");
                assertEquals(result.createdScenarioNames().get(i), scenario.get("name"));
                assertEquals(cartesian ? null : result.seed().toString(), scenario.get("seed"));
                String xml = Files.readString(project.resolve(result.createdScenarioNames().get(i)).resolve("Demo.xml"));
                assertTrue(xml.contains("<A/>") || xml.contains("<B/>"));
                assertEquals(xml.contains("<A/>") ? "ModeSpec=A" : "ModeSpec=B", scenario.get("combination"));
                assertEquals("", Objects.toString(scenario.get("dataset"), ""));
                assertEquals(scenario.get("combination"),
                        ScenarioCatalog.parseCombination((String) scenario.get("remarks")));
            }
        } finally {
            context.setFileLocation(oldLocation);
            context.setProjName(oldProject);
            context.setToolMode(oldMode);
        }
    }

    // Seed 42 on main (1fec8ea). The XML transformer uses platform line endings.
    private void assertMainFolderBytes(Path project, List<String> names) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        assertEquals(List.of("Run_001", "Run_002", "Run_003", "Run_004"), names);
        for (String name : names) {
            try (var files = Files.list(project.resolve(name))) {
                for (Path file : files.sorted(Comparator.comparing(Path::toString)).toList()) {
                    digest.update(file.getFileName().toString().getBytes(StandardCharsets.UTF_8));
                    digest.update(Files.readAllBytes(file));
                }
            }
        }
        String expected = System.lineSeparator().equals("\r\n")
                ? "69d443da70ba7f99a35d18ad31d1c1ce37a166d4027cf043de746a634409073c"
                : "8d00ab47ccadf3edeb49d1f55845e6ea2dff79f5f9cc81e763fb65e38d24632c";
        assertEquals(expected, HexFormat.of().formatHex(digest.digest()));
    }

    private Path createProject(String run) throws Exception {
        Path project = Files.createDirectories(directory.resolve(run).resolve("Demo"));
        Files.writeString(project.resolve("Demo.xml"), "<Scenario><ModeSpec><A> </A><B> </B></ModeSpec></Scenario>");
        var variables = ArrayListMultimap.<TreePath, String>create();
        variables.put(new TreePath("Scenario"), "Speed,double,50,0,100");
        variables.put(new TreePath(new String[]{"Scenario", "ModeSpec", "A"}), "Flag,boolean,false");
        variables.put(new TreePath(new String[]{"Scenario", "ModeSpec", "B"}), "Flag,boolean,false");
        var constraints = ArrayListMultimap.<TreePath, String>create();
        constraints.put(new TreePath("Scenario"), "@Speed > 20");
        try (var stream = new ObjectOutputStream(Files.newOutputStream(project.resolve("Demo.ssdvar")))) {
            stream.writeObject(variables);
        }
        try (var stream = new ObjectOutputStream(Files.newOutputStream(project.resolve("Demo.ssdcon")))) {
            stream.writeObject(constraints);
        }
        return project;
    }
}
