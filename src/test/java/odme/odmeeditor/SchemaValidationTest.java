package odme.odmeeditor;

import odme.core.FileConvertion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xml.schema.SesSchema;
import xml.schema.SesValidator;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarFile;

import static org.assertj.core.api.Assertions.assertThat;
import static xml.schema.SesSchema.MODEL;
import static xml.schema.SesSchema.SCENARIO;

class SchemaValidationTest {
    @TempDir Path project;

    private static final String VALID = """
            <entity name="Approach">
              <aspect name="Location">
                <entity name="Runway"><var name="length"/></entity>
              </aspect>
            </entity>
            """;
    private static final String SIBLINGS = """
            <entity name="Root">
              <aspect name="Parts"><entity name="Plane"/><entity name="Plane"/></aspect>
            </entity>
            """;
    private static final String NESTED = """
            <entity name="Root">
              <aspect name="Parts">
                <entity name="Plane"><aspect name="Inside"><entity name="Plane"/></aspect></entity>
              </aspect>
            </entity>
            """;
    private static final String VARIABLES = """
            <entity name="Root">
              <var name="speed"/>
              <var name="speed"/>
            </entity>
            """;
    private static final String UNKNOWN = "<entity name=\"Root\">\n  <unknown/>\n</entity>";
    private static final String PRUNED = "<entity name=\"Runway\"><entity name=\"EDDS_RWY25\"/></entity>";
    private static final String MERGED = """
            <entity name="Runway">
              <entity name="EDDS_RWY25"/>
              <behaviour name="B2"><root main_tree_to_execute="B2">
                <BehaviourTree ID="B2"><Action name="See"/></BehaviourTree>
              </root></behaviour>
              <operationalScenario id="OS-2">
                <name>Cloud break-out</name><description>Descend</description>
                <behaviorTree name="B2"/><requirementRef id="R1"/>
              </operationalScenario>
              <requirement id="R1"><text>Shall detect.</text><scenarioRef id="OS-2"/></requirement>
            </entity>
            """;

    private Path xml(String contents) throws Exception {
        return Files.writeString(project.resolve("input.xml"), contents);
    }

    private void invalid(String contents, SesSchema mode) throws Exception {
        var problems = SesValidator.validate(xml(contents), mode);
        assertThat(problems).isNotEmpty();
        assertThat(problems.get(0).line()).isPositive();
        assertThat(problems.get(0).column()).isPositive();
        assertThat(problems.get(0).message()).isNotBlank();
        assertThat(SesValidator.message(mode, problems).lines().count()).isEqualTo(1L + problems.size());
    }

    @Test
    void validModelHasAConciseMessage() throws Exception {
        var issues = SesValidator.validate(xml(VALID), MODEL);
        assertThat(issues).isEmpty();
        assertThat(SesValidator.message(MODEL, issues)).isEqualTo("Valid. The model matches the ODME schema.");
        assertThat(SesValidator.message(SCENARIO, issues)).isEqualTo("Valid. The scenario matches the ODME schema.");
    }

    @Test void duplicateSiblingNames() throws Exception { invalid(SIBLINGS, MODEL); }
    @Test void repeatedNameInsideEntity() throws Exception { invalid(NESTED, MODEL); }
    @Test void duplicateVariableNames() throws Exception { invalid(VARIABLES, MODEL); }
    @Test void unknownElement() throws Exception { invalid(UNKNOWN, MODEL); }

    @Test
    void onlyScenariosAllowEntitiesAsDirectChildren() throws Exception {
        invalid(PRUNED, MODEL);
        assertThat(SesValidator.validate(xml(PRUNED), SCENARIO)).isEmpty();
    }

    @Test
    void scenariosRetainAllFourModelChecks() throws Exception {
        for (String invalid : List.of(SIBLINGS, NESTED, VARIABLES, UNKNOWN)) invalid(invalid, SCENARIO);
    }

    @Test
    void mergedScenarioAcceptsBehaviorAndTypedOperationalRecords() throws Exception {
        assertThat(SesValidator.validate(xml(MERGED), SCENARIO)).isEmpty();
        invalid(MERGED.replace("</operationalScenario>", "<wrong/></operationalScenario>"), SCENARIO);
    }

    @Test
    void modelUsesTheExactWrittenSchemaAndScenariosAddOnlyOneParticle() throws Exception {
        var file = project.resolve("ses.xsd");
        new FileConvertion().createSES(file.toString());
        assertThat(Files.readString(file)).isEqualTo(MODEL.text());
        assertThat(SCENARIO.text().replace("                    <xs:element ref=\"entity\"/>\r\n", ""))
                .isEqualTo(MODEL.text());
    }

    private Path add(ScenarioCatalog catalog, String name, String content) throws Exception {
        catalog.append(name, "", "", null);
        var folder = Files.createDirectory(project.resolve(name));
        if (content != null) Files.writeString(folder.resolve("xmlforxsd.xml"), content);
        return folder;
    }

    @Test
    void damagedAndMissingFilesEachProduceOneProblemAndDoNotStopTheBatch() throws Exception {
        var catalog = ScenarioCatalog.load(project);
        add(catalog, "Broken", "<entity><bad>");
        add(catalog, "Missing", null);
        add(catalog, "Good", PRUNED);
        add(catalog, "Invalid", UNKNOWN);
        catalog.save();
        var report = ScenarioValidation.check(project);
        assertThat(report.scenarios()).isEqualTo(4);
        assertThat(report.files()).isEqualTo(4);
        assertThat(report.problems()).extracting(ScenarioValidation.Finding::scenario)
                .containsExactly("Broken", "Missing", "Invalid");
        assertThat(report.problems().get(0).problem().line()).isPositive();
        assertThat(report.problems().get(1).problem().message()).contains("xmlforxsd.xml");
    }

    private Map<Path, String> snapshot() throws Exception {
        var files = new TreeMap<Path, String>();
        try (var all = Files.walk(project)) {
            for (var file : all.filter(Files::isRegularFile).toList()) {
                files.put(file, Files.getLastModifiedTime(file) + " " + Files.readString(file));
            }
        }
        return files;
    }

    @Test
    void batchCountsExistingMergedFilesSkipsInitAndNeverWrites() throws Exception {
        var catalog = ScenarioCatalog.load(project);
        add(catalog, "InitScenario", UNKNOWN);
        add(catalog, "Static", PRUNED);
        var dynamic = add(catalog, "Dynamic", PRUNED);
        Files.writeString(dynamic.resolve("OutputBehaviourxml.xml"), "<root/>");
        var merged = Files.writeString(dynamic.resolve("MergedXMLforxsd.xml"), MERGED);
        catalog.save();
        var before = snapshot();
        var report = ScenarioValidation.check(project);
        assertThat(report.summary()).isEqualTo("2 scenarios checked, 3 files, 0 problems");
        assertThat(snapshot()).isEqualTo(before);
        Files.writeString(merged, UNKNOWN);
        var bad = ScenarioValidation.check(project);
        assertThat(bad.problems()).hasSize(1);
        var row = bad.problems().get(0);
        assertThat(row.scenario()).isEqualTo("Dynamic");
        assertThat(row.file()).isEqualTo("MergedXMLforxsd.xml");
        assertThat(row.problem().line()).isEqualTo(2);
    }

    @Test
    void syntheticPrunedBatchAtRunwayScale() throws Exception {
        var catalog = ScenarioCatalog.load(project);
        for (int i = 0; i < 900; i++) {
            var folder = add(catalog, "Flight" + i, PRUNED);
            if (i < 45) Files.writeString(folder.resolve("MergedXMLforxsd.xml"), MERGED);
        }
        catalog.save();
        long start = System.nanoTime();
        var report = ScenarioValidation.check(project);
        System.out.println("B3 synthetic batch (ms): " + (System.nanoTime() - start) / 1_000_000);
        assertThat(report.summary()).isEqualTo("900 scenarios checked, 945 files, 0 problems");
        invalid(MERGED, MODEL);
    }

    @Test
    void ignoresUnreachableSchemaHintsForValidAndInvalidContent() throws Exception {
        String hint = "<entity xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
                + "xsi:noNamespaceSchemaLocation=\"https://invalid.invalid/wrong.xsd\" ";
        for (String contents : List.of(VALID, UNKNOWN)) {
            var original = SesValidator.validate(xml(contents), MODEL);
            assertThat(SesValidator.validate(xml(contents.replaceFirst("<entity ", hint)), MODEL)).isEqualTo(original);
        }
    }

    @Test
    void rejectsDoctypeBeforeResolvingExternalEntities() throws Exception {
        var secret = Files.writeString(project.resolve("secret.txt"), "PRIVATE");
        String xml = "<!DOCTYPE entity [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]>"
                + "<entity name=\"Root\">&x;</entity>";
        var problems = SesValidator.validate(xml(xml), MODEL);
        assertThat(problems).hasSize(1);
        assertThat(problems.get(0).message()).containsIgnoringCase("DOCTYPE").doesNotContain("PRIVATE");
    }

    @Test
    void assertionAloneFailsWithOneXercesImplementation() throws Exception {
        var loader = SesValidator.class.getClassLoader();
        assertThat(Collections.list(loader.getResources("org/apache/xerces/parsers/SAXParser.class"))).hasSize(1);
        assertThat(SesValidator.validate(xml(VARIABLES), MODEL)).isNotEmpty();
        assertThat(SesValidator.validate(xml(VARIABLES.replaceFirst("speed", "height")), MODEL)).isEmpty();
    }

    @Test
    void packagedValidatorUsesOnlyTheShadedJarWhenPresent() throws Exception {
        // ODME CI builds the application before Surefire. A clean test-only build has no jar yet.
        var jar = Path.of("target", "SESEditor-2.0.0-SNAPSHOT.jar");
        if (!Files.isRegularFile(jar)) return;
        try (var archive = new JarFile(jar.toFile())) {
            assertThat(archive.getEntry("org/apache/xerces/jaxp/validation/XMLSchema11Factory.class")).isNotNull();
            var classes = archive.stream().map(java.util.jar.JarEntry::getName)
                    .filter(name -> name.startsWith("org/apache/xerces/") && name.endsWith(".class")).toList();
            assertThat(classes).isNotEmpty().doesNotHaveDuplicates();
        }
        Thread thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try (var isolated = new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            thread.setContextClassLoader(isolated);
            var validator = isolated.loadClass("xml.schema.SesValidator");
            var schema = isolated.loadClass("xml.schema.SesSchema");
            var mode = schema.getField("MODEL").get(null);
            var validate = validator.getMethod("validate", Path.class, schema);
            assertThat((List<?>) validate.invoke(null, xml(VALID), mode)).isEmpty();
            assertThat((List<?>) validate.invoke(null, xml(VARIABLES), mode)).isNotEmpty();
            System.out.println("B3 shaded jar bytes: " + Files.size(jar) + ", isolated assertion check passed");
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
