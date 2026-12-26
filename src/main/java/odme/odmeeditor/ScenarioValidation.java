package odme.odmeeditor;

import xml.schema.SesSchema;
import xml.schema.SesValidator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Check the saved artifacts directly. Opening a scenario would regenerate files. */
record ScenarioValidation(int scenarios, int files, List<Finding> problems) {
    record Finding(String scenario, String file, SesValidator.Problem problem) {}

    static ScenarioValidation check(Path project) throws IOException {
        var problems = new ArrayList<Finding>();
        int scenarios = 0;
        int files = 0;
        for (String name : ScenarioCatalog.load(project).names()) {
            if ("InitScenario".equals(name)) continue;
            scenarios++;
            files++;
            if (!ScenarioContent.validName(name) || Files.isSymbolicLink(project.resolve(name))) {
                problems.add(new Finding(name, "xmlforxsd.xml",
                        new SesValidator.Problem(0, 0, "Invalid scenario folder.")));
                continue;
            }
            Path folder = project.resolve(name);
            checkFile(name, folder.resolve("xmlforxsd.xml"), problems);
            Path merged = folder.resolve("MergedXMLforxsd.xml");
            if (!Files.notExists(merged, LinkOption.NOFOLLOW_LINKS)) {
                files++;
                checkFile(name, merged, problems);
            }
        }
        return new ScenarioValidation(scenarios, files, List.copyOf(problems));
    }

    private static void checkFile(String scenario, Path path, List<Finding> problems) {
        String file = path.getFileName().toString();
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            problems.add(new Finding(scenario, file,
                    new SesValidator.Problem(0, 0, file + " is missing or is not a regular file.")));
            return;
        }
        for (var problem : SesValidator.validate(path, SesSchema.SCENARIO)) {
            problems.add(new Finding(scenario, file, problem));
        }
    }

    String summary() {
        return scenarios + (scenarios == 1 ? " scenario" : " scenarios") + " checked, "
                + files + (files == 1 ? " file, " : " files, ")
                + problems.size() + (problems.size() == 1 ? " problem" : " problems");
    }
}
