package odme.sampling;

import odme.sampling.SlicedLatinHypercube.ParameterId;
import odme.sampling.SlicedLatinHypercube.Slice;
import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SlicedLatinHypercubeTest {
    private static Slice slice(String name, int k, List<String> constraints, String... names) {
        Scenario scenario = new Scenario();
        var parameters = Arrays.stream(names).map(variable -> {
            Parameter parameter = new Parameter();
            parameter.setName(variable);
            parameter.setType("float");
            parameter.setMin(0.0);
            parameter.setMax(1.0);
            return parameter;
        }).toList();
        scenario.setParameters(parameters);
        scenario.setConstraint(constraints);
        return new Slice(name, scenario, parameters, Map.of(), k);
    }

    private static int stratum(Map<String, String> row, String name, int count) {
        return (int) (Double.parseDouble(row.get(name)) * count);
    }

    @ParameterizedTest
    @EnumSource(Fallback.class)
    void incrementalRepairMatchesFullEvaluation(Fallback fallback) {
        var slices = new ArrayList<Slice>();
        var constraints = List.of("@a < 0.6", "@b < @c", "if (@d > 0.5) then (@e < @f) else true");
        for (int i = 0; i < 10; i++) {
            slices.add(slice("P" + i, 20, constraints, "a", "b", "c", "d", "e", "f"));
        }
        var options = new SamplingOptions(fallback, 200, 4, 20);
        var referenceRandom = new Random(42);
        var random = new Random(42);
        var full = SlicedLatinHypercube.generate(slices, options, referenceRandom, false);
        var incremental = SlicedLatinHypercube.generate(slices, options, random);

        assertEquals(full.rows(), incremental.rows());
        assertEquals(referenceRandom.nextLong(), random.nextLong());
        var expected = full.report();
        var actual = incremental.report();
        assertEquals(expected.rejected(), actual.rejected());
        assertEquals(expected.repairedByPairing(), actual.repairedByPairing());
        assertEquals(expected.repairedBySwapping(), actual.repairedBySwapping());
        assertEquals(expected.resampled(), actual.resampled());
        assertEquals(expected.skipped(), actual.skipped());
        assertEquals(expected.shortfalls(), actual.shortfalls());
        assertTrue(actual.repairedByPairing() > 0 && actual.repairedBySwapping() > 0);
        assertTrue(fallback == Fallback.SKIP ? actual.skipped() > 0 : actual.resampled() > 0);
        assertTrue(actual.attempts() < expected.attempts());
    }

    @Test
    void oneSwapChecksOnlyTheAffectedConstraintOnEachPointAndUndoCostsNothing() {
        var constraints = new ArrayList<String>();
        constraints.add("@x < 0.5");
        for (int i = 1; i < 10; i++) {
            constraints.add("@y < " + i);
        }
        var input = List.of(slice("P", 2, constraints, "x", "y"));
        var before = SlicedLatinHypercube.generate(input, new SamplingOptions(Fallback.SKIP, 1, 0, 0), new Random(7));
        var after = SlicedLatinHypercube.generate(input, new SamplingOptions(Fallback.SKIP, 1, 0, 1), new Random(7));

        // Exactly one high x tries the only low x. The partner fails, so both cells must be restored.
        assertEquals(1, after.report().rejected());
        assertEquals(before.rows(), after.rows());
        assertEquals(20, before.report().attempts());
        assertEquals(22, after.report().attempts());
    }

    @Test
    void infeasibleFirstPointSkipsPartnerEvaluation() {
        var inputs = List.of(slice("one", 1, List.of("@x > 2"), "x"),
                slice("two", 1, List.of("@x >= 0"), "x"));
        var result = SlicedLatinHypercube.generate(inputs, new SamplingOptions(Fallback.SKIP, 1, 0, 1), new Random(7));
        assertEquals(1, result.report().accepted());
        assertEquals(3, result.report().attempts());
    }

    @Test
    void resampleChecksTheUnionOfAffectedConstraintsOnce() {
        var input = slice("P", 1, List.of("@x + @y > 2", "@x >= 0", "@z >= 0"), "x", "y", "z");
        var options = new SamplingOptions(Fallback.RESAMPLE, 1, 0, 0);
        var result = SlicedLatinHypercube.generate(List.of(input), options, new Random(7));
        assertEquals(1, result.report().skipped());
        assertEquals(3 + 2, result.report().attempts());
    }

    @Test
    void explicitRepairLimitsReproduceThePreviousSeededDesign() {
        var input = slice("P", 5, List.of("@x < @y"), "x", "y");
        var options = new SamplingOptions(Fallback.SKIP, 200, 10, 100);
        var result = SlicedLatinHypercube.generate(List.of(input), options, new Random(7));

        // Captured on 713556e before the default repair limits changed.
        assertEquals(List.of(
                Map.of("x", "0.2267541142181182", "y", "0.2724429369844727"),
                Map.of("x", "0.7216497776331033", "y", "0.7224440009773561"),
                Map.of("x", "0.9416354315553594", "y", "0.9569519661130522"),
                Map.of("x", "0.47038295552926135", "y", "0.517793559124047"),
                Map.of("x", "0.11875409345377316", "y", "0.18824052053837687")), result.rows().get(0));
        assertEquals(2, result.report().repairedByPairing());
        assertEquals(1, result.report().repairedBySwapping());
    }

    @Test
    void fullDesignAndEachSliceAreLatinHypercubesIncludingSparseParameters() {
        var slices = new ArrayList<Slice>();
        for (int i = 0; i < 4; i++) {
            slices.add(slice("P" + i, 5, List.of(), i % 2 == 0
                    ? new String[]{"x", "y", "z", "subset"} : new String[]{"x", "y", "z"}));
        }
        var result = SlicedLatinHypercube.generate(slices, SamplingOptions.DEFAULT, new Random(42));
        assertEquals(20, result.report().accepted());
        for (String name : List.of("x", "y", "z", "subset")) {
            int fineCount = name.equals("subset") ? 10 : 20;
            Set<Integer> fine = new HashSet<>();
            for (var rows : result.rows()) {
                if (!rows.get(0).containsKey(name)) {
                    continue;
                }
                Set<Integer> blocks = new HashSet<>();
                for (var row : rows) {
                    assertTrue(fine.add(stratum(row, name, fineCount)));
                    assertTrue(blocks.add(stratum(row, name, 5)));
                }
                assertEquals(5, blocks.size());
            }
            assertEquals(fineCount, fine.size());
        }
    }

    @Test
    void canonicalAliasesShareAStratumColumnByDomainPathAndVariable() {
        var id = new ParameterId(List.of("Root", "Shared"), "x");
        var first = slice("one", 4, List.of(), "local_x");
        var second = slice("two", 4, List.of(), "x");
        var design = SlicedLatinHypercube.generate(List.of(
                new Slice(first.name(), first.constraints(), Map.of(), first.parameters(), Map.of("local_x", id), 4),
                new Slice(second.name(), second.constraints(), Map.of(), second.parameters(), Map.of("x", id), 4)),
                SamplingOptions.DEFAULT, new Random(7));
        Set<Integer> fine = new HashSet<>();
        design.rows().get(0).forEach(row -> assertTrue(fine.add(stratum(row, "local_x", 8))));
        design.rows().get(1).forEach(row -> assertTrue(fine.add(stratum(row, "x", 8))));
        assertEquals(8, fine.size());
    }

    @Test
    void singlePointSlicesKeepEveryAcceptedStratumDistinct() {
        var slices = new ArrayList<Slice>();
        for (int i = 0; i < 10; i++) {
            slices.add(slice("P" + i, 1, List.of("@x < 0.5"), "x"));
        }
        var result = SlicedLatinHypercube.generate(slices, SamplingOptions.DEFAULT, new Random(42));
        var report = result.report();
        assertEquals(5, report.accepted());
        Set<Integer> fine = new HashSet<>();
        result.rows().forEach(rows -> rows.forEach(row -> {
            assertTrue(Double.parseDouble(row.get("x")) < 0.5);
            assertTrue(fine.add(stratum(row, "x", 10)));
        }));
        assertEquals(report.rejected(), report.repairedByPairing() + report.repairedBySwapping()
                + report.resampled() + report.skipped());
        assertEquals(5, report.shortfalls().size());
    }

    @Test
    void crossSliceSwapFixesBothEndpointsAndKeepsTheirJitter() {
        var base = List.of(slice("one", 1, List.of(), "x"), slice("two", 1, List.of(), "x"));
        var initial = SlicedLatinHypercube.generate(base, SamplingOptions.DEFAULT, new Random(13));
        var constrained = new ArrayList<Slice>();
        for (int i = 0; i < 2; i++) {
            boolean low = stratum(initial.rows().get(i).get(0), "x", 2) == 0;
            constrained.add(slice("P" + i, 1, List.of(low ? "@x >= 0.5" : "@x < 0.5"), "x"));
        }
        var result = SlicedLatinHypercube.generate(constrained, new SamplingOptions(Fallback.SKIP, 1, 0, 1), new Random(13));
        assertEquals(2, result.report().repairedBySwapping());
        for (int i = 0; i < 2; i++) {
            double before = Double.parseDouble(initial.rows().get(i).get(0).get("x"));
            double after = Double.parseDouble(result.rows().get(i).get(0).get("x"));
            assertEquals(before < 0.5 ? before + 0.5 : before - 0.5, after, 1e-14);
        }
    }

    @ParameterizedTest
    @EnumSource(Fallback.class)
    void impossibleSlicesReportShortfallsAndRespectEachSamplesBudget(Fallback fallback) {
        var slices = List.of(slice("first", 3, List.of("@x > 2"), "x"), slice("second", 3, List.of(), "x"));
        var options = new SamplingOptions(fallback, 7, 0, 0);
        var result = SlicedLatinHypercube.generate(slices, options, new Random(19));
        assertEquals(result, SlicedLatinHypercube.generate(slices, options, new Random(19)));
        assertTrue(result.rows().get(0).isEmpty());
        assertEquals(3, result.rows().get(1).size());
        assertEquals(3, result.report().skipped());
        assertEquals(fallback == Fallback.SKIP ? 6 : 6 + 3 * 7, result.report().attempts());
        assertEquals(List.of(new SamplingReport.Shortfall("first", 3, 0)), result.report().shortfalls());
    }

    @Test
    void pairingRepairsMismatchesWithoutChangingTheFeasibleRows() {
        var plain = slice("P", 20, List.of(), "x", "y");
        plain.parameters().forEach(parameter -> parameter.setType("boolean"));
        var options = new SamplingOptions(Fallback.SKIP, 1, 100, 0);
        var before = SlicedLatinHypercube.generate(List.of(plain), options, new Random(11));
        var constrained = new Slice("P", List.of("@x == @y"), Map.of(), plain.parameters(), Map.of(), 20);
        var after = SlicedLatinHypercube.generate(List.of(constrained), options, new Random(11));
        assertTrue(after.report().rejected() > 0);
        assertEquals(after.report().rejected(), after.report().repairedByPairing());
        assertEquals(20, after.report().accepted());
        for (int i = 0; i < 20; i++) {
            var original = before.rows().get(0).get(i);
            var repaired = after.rows().get(0).get(i);
            assertEquals(repaired.get("x"), repaired.get("y"));
            if (original.get("x").equals(original.get("y"))) {
                assertEquals(original, repaired);
            }
        }
    }

    @Test
    void crossSliceSwapsPreserveBlocksWhenSlicesHaveMultipleRows() {
        var base = List.of(slice("left", 5, List.of(), "x"), slice("right", 5, List.of(), "x"));
        var before = SlicedLatinHypercube.generate(base, SamplingOptions.DEFAULT, new Random(13));
        List<Slice> constrained = new ArrayList<>();
        // Each slice needs the opposite fine stratum in every block.
        for (int i = 0; i < 2; i++) {
            var excluded = before.rows().get(i).stream().map(row -> stratum(row, "x", 10))
                    .map(fine -> "(@x < " + fine / 10.0 + " || @x >= " + (fine + 1) / 10.0 + ")")
                    .collect(java.util.stream.Collectors.joining(" && "));
            constrained.add(new Slice(base.get(i).name(), List.of(excluded), Map.of(), base.get(i).parameters(), Map.of(), 5));
        }
        var result = SlicedLatinHypercube.generate(constrained, new SamplingOptions(Fallback.SKIP, 1, 0, 200), new Random(13));
        assertEquals(10, result.report().repairedBySwapping());
        Set<Integer> fine = new HashSet<>();
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 5; j++) {
                var repaired = result.rows().get(i).get(j);
                assertEquals(stratum(before.rows().get(i).get(j), "x", 5), stratum(repaired, "x", 5));
                assertTrue(fine.add(stratum(repaired, "x", 10)));
            }
        }
    }

    @Test
    void fallbackRedrawsOnlyBrokenConstraintParameters() {
        var initial = List.of(slice("P", 20, List.of(), "x", "y"));
        var constrained = List.of(slice("P", 20, List.of("@x < 0.5"), "x", "y"));
        var options = new SamplingOptions(Fallback.RESAMPLE, 200, 0, 0);
        var before = SlicedLatinHypercube.generate(initial, options, new Random(42));
        var after = SlicedLatinHypercube.generate(constrained, options, new Random(42));
        assertEquals(10, after.report().resampled());
        for (int i = 0; i < 20; i++) {
            assertEquals(before.rows().get(0).get(i).get("y"), after.rows().get(0).get(i).get("y"));
            assertTrue(Double.parseDouble(after.rows().get(0).get(i).get("x")) < 0.5);
        }
    }
}
