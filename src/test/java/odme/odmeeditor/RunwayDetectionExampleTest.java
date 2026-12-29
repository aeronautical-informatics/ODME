package odme.odmeeditor;

import odme.core.EditorContext;
import odme.sampling.Fallback;
import odme.sampling.SamplingOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunwayDetectionExampleTest {
    private static final String NAME = "RunwayDetection";
    private static final Path EXAMPLE = Path.of("examples", NAME);
    private static final Pattern MARKDOWN_LINK = Pattern.compile("!?\\[[^\\]]*\\]\\(([^)]+)\\)");

    @TempDir
    Path directory;

    private Path copyProject() throws IOException {
        Path project = directory.resolve(NAME);
        try (var paths = Files.walk(EXAMPLE)) {
            for (Path source : paths.toList()) {
                Files.copy(source, project.resolve(EXAMPLE.relativize(source)));
            }
        }
        return project;
    }

    @Test
    void loadsRunwayDetectionProject() throws Exception {
        Path project = copyProject();
        var loaded = ProjectLoadData.load(project, project.getFileName().toString());
        assertEquals(NAME, loaded.name());
    }

    @Test
    void operationalScenariosLinkToBehaviorTrees() throws IOException {
        Path project = copyProject();
        var data = OperationalScenarios.load(project);
        assertEquals(5, data.size());
        assertEquals(5, data.requirementCount());
        for (int i = 0; i < data.size(); i++) {
            var scenario = data.get(i);
            String tree = scenario.path("behaviorTree").asText();
            assertFalse(tree.isBlank(), () -> "Missing tree for " + scenario.path("id"));
            Path file = project.resolve("BehaviorTrees").resolve(tree + ".xml");
            assertTrue(Files.isRegularFile(file), file::toString);
        }
    }

    @Test
    void validatesAllFiveScenarios() throws IOException {
        var result = ScenarioValidation.check(copyProject());
        assertEquals(5, result.scenarios());
        assertTrue(result.problems().isEmpty(), () -> result.problems().toString());
    }

    @Test
    void generatesOneScenarioPerCombination() throws Exception {
        Path project = copyProject();
        var context = EditorContext.getInstance();
        String oldLocation = context.getFileLocation();
        String oldProject = context.getProjName();
        String oldMode = context.getToolMode();
        try {
            context.setFileLocation(project.getParent().toString());
            context.setProjName(NAME);
            context.setToolMode("ses");
            var options = new SamplingOptions(Fallback.RESAMPLE, SamplingOptions.DEFAULT.attemptFactor());
            var result = AutomaticScenarioGeneration.generateAll("AutoScenario", 1, 42L, options);
            assertEquals(225, result.createdCount());
        } finally {
            context.setFileLocation(oldLocation);
            context.setProjName(oldProject);
            context.setToolMode(oldMode);
        }
    }

    @Test
    void relativeReadmeLinksAndImagesExist() throws IOException {
        checkLinks(Path.of("README.md"));
        checkLinks(EXAMPLE.resolve("README.md"));
    }

    private static void checkLinks(Path readme) throws IOException {
        var links = MARKDOWN_LINK.matcher(Files.readString(readme));
        while (links.find()) {
            URI target = URI.create(links.group(1));
            if (target.isAbsolute() || target.getPath().isEmpty()) continue;
            Path file = readme.resolveSibling(target.getPath()).normalize();
            assertTrue(Files.isRegularFile(file), () -> readme + " references missing file " + file);
        }
    }
}
