package odme.sampling;

import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SamplingFallbackTest {
    private Scenario model(String... constraints) {
        Parameter x = new Parameter();
        x.setName("x");
        x.setType("double");
        x.setMin(0.0);
        x.setMax(1.0);
        Scenario scenario = new Scenario();
        scenario.setParameters(List.of(x));
        scenario.setConstraint(List.of(constraints));
        return scenario;
    }

    private SamplingResult sample(Scenario scenario, SamplingOptions options) {
        return new SamplingManager(42L).generateSampleRows(scenario, 100, false, options);
    }

    @Test
    void defaultsKeepExactlyTheValidSubsetOfOneDesign() throws Exception {
        assertEquals(new SamplingOptions(Fallback.SKIP, 200), SamplingOptions.DEFAULT);
        var constrained = model("@x < 0.5");
        var result = sample(constrained, SamplingOptions.DEFAULT);
        assertEquals(50, result.report().rejected());
        assertEquals(50, result.report().skipped());
        assertEquals(List.of(new SamplingReport.Shortfall("Current model", 100, 50)), result.report().shortfalls());
        assertEquals(new SamplingManager(42L).generateSampleRows(constrained, 100, false), result.rows());
        var valid = sample(model(), SamplingOptions.DEFAULT).rows().stream()
                .filter(row -> Double.parseDouble(row.get("x")) < 0.5).toList();
        assertEquals(valid, result.rows());
        assertEquals(50, valid.stream().map(row -> (int) (100 * Double.parseDouble(row.get("x")))).distinct().count());
    }

    @ParameterizedTest
    @EnumSource(Fallback.class)
    void replayAndUnconstrainedDesign(Fallback fallback) {
        var options = new SamplingOptions(fallback, 200);
        var result = sample(model("@x < 0.5"), options);
        assertEquals(result, sample(model("@x < 0.5"), options));
        assertEquals(fallback == Fallback.SKIP ? 50 : 100, result.rows().size());
        assertTrue(result.rows().stream().allMatch(row -> Double.parseDouble(row.get("x")) < 0.5));
        assertEquals(result.report().rejected(), result.report().repairedByPairing() + result.report().repairedBySwapping()
                + result.report().resampled() + result.report().skipped());
        var full = sample(model(), options);
        assertEquals(new SamplingReport(100, 100, 0, 100, fallback), full.report());
        assertEquals(new LatinHypercubeSampler(42L).generateNormalizedSamples(1, 100).stream()
                        .map(point -> Double.toString(point[0])).toList(),
                full.rows().stream().map(row -> row.get("x")).toList());
    }

    @Test
    void impossibleConstraintStopsAtExactBudget() {
        assertThrows(IllegalArgumentException.class, () -> new SamplingOptions(Fallback.SKIP, 0));
        var impossible = model("@x > 2");
        assertEquals(100, sample(impossible, new SamplingOptions(Fallback.SKIP, 200, 0, 0)).report().attempts());
        for (int factor : List.of(1, 11)) {
            var result = sample(impossible, new SamplingOptions(Fallback.RESAMPLE, factor, 0, 0));
            assertTrue(result.rows().isEmpty());
            assertEquals(100L + 100L * factor, result.report().attempts());
            assertEquals(100, result.report().skipped());
        }
    }

    @Test
    void exhaustionKeepsPartialResults() {
        var result = sample(model("@x < 0.01"), new SamplingOptions(Fallback.RESAMPLE, 1, 0, 0));
        assertTrue(result.rows().size() > 0 && result.rows().size() < 100);
        assertEquals(100 + 99, result.report().attempts());
        assertEquals(result.rows().size(), result.report().accepted());
    }

    @ParameterizedTest
    @EnumSource(Fallback.class)
    void invalidExpressionDoesNotConsumeTheSeed(Fallback fallback) {
        var manager = new SamplingManager(42L);
        var options = new SamplingOptions(fallback, 1);
        assertThrows(IllegalArgumentException.class,
                () -> manager.generateSampleRows(model("@x <"), 100, false, options));
        assertEquals(sample(model(), options), manager.generateSampleRows(model(), 100, false, options));
    }

    @ParameterizedTest
    @EnumSource(Fallback.class)
    void seededDistributionRowsReplay(Fallback fallback) {
        var scenario = model("@x < 0.5");
        Parameter distribution = new Parameter();
        distribution.setName("noise");
        distribution.setType("distribution");
        distribution.setDistributionName("uniformDistribution");
        distribution.setDistributionDetails("min=0___max=1");
        scenario.setParameters(List.of(distribution, scenario.getParameters().get(0)));
        var options = new SamplingOptions(fallback, 200);
        var first = new SamplingManager(42L).generateSampleRows(scenario, 10, true, options);
        assertFalse(first.rows().isEmpty());
        assertEquals(first, new SamplingManager(42L).generateSampleRows(scenario, 10, true, options));
    }

    @Test
    void zeroAcceptedCsvStillHasItsHeader(@TempDir Path directory) throws Exception {
        Path yaml = directory.resolve("model.yaml");
        Files.writeString(yaml, """
                Scenario:
                  Sensor:
                    Range: {type: double, min: 0, max: 1}
                    HasConstraint:
                      IntraConstraint: '@Range > 2'
                """);
        Path csv = directory.resolve("samples.csv");
        var result = new SamplingManager(42L).generateSamples(yaml.toString(), 100, csv.toString(), SamplingOptions.DEFAULT);
        assertEquals(0, result.report().accepted());
        assertEquals(List.of("Sensor_Range"), Files.readAllLines(csv));
    }
}
