package odme.sampling;

import odme.sampling.model.Parameter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Manual JAIS synthetic study. Run this main class with the test classpath and the default JVM heap. */
public final class ConditionalSamplingStudy {
    private static SlicedLatinHypercube.Slice slice(int dimensions, int count) {
        List<Parameter> parameters = new ArrayList<>();
        List<String> constraints = new ArrayList<>();
        for (int j = 0; j < dimensions; j++) {
            Parameter parameter = new Parameter();
            parameter.setName("x_" + j);
            parameter.setType("double");
            parameter.setMin(0.0);
            parameter.setMax(1.0);
            parameters.add(parameter);
            if (j % 5 == 0) {
                constraints.add("if (@x_" + j + " > 0.5) then (@x_" + (j + 1) + " < 0.5) else true");
            }
        }
        return new SlicedLatinHypercube.Slice("synthetic", constraints, Map.of(), parameters, Map.of(), count);
    }

    public static void main(String[] args) {
        System.err.printf("Java %s, max heap %d bytes%n", System.getProperty("java.version"), Runtime.getRuntime().maxMemory());
        SlicedLatinHypercube.generate(List.of(slice(10, 100)), SamplingOptions.DEFAULT, new Random(41));
        System.out.println("dimensions,mode,seed,delivered,resampled,share_of_delivered_pct,seconds");
        for (int dimensions : List.of(10, 20, 50, 100)) {
            var inputs = List.of(slice(dimensions, 1000));
            for (int seed = 42; seed <= 46; seed++) {
                for (Fallback mode : Fallback.values()) {
                    long start = System.nanoTime();
                    var result = SlicedLatinHypercube.generate(inputs, new SamplingOptions(mode, 200), new Random(seed));
                    double seconds = (System.nanoTime() - start) / 1e9;
                    var report = result.report();
                    if (result.rows().get(0).size() != report.accepted() || report.requested() != 1000
                            || report.rejected() != report.repairedByPairing() + report.repairedBySwapping()
                            + report.resampled() + report.skipped()) {
                        throw new AssertionError(report);
                    }
                    System.out.printf(Locale.ROOT, "%d,%s,%d,%d,%d,%.3f,%.3f%n", dimensions, mode, seed,
                            report.accepted(), report.resampled(), 100.0 * report.resampled() / report.accepted(), seconds);
                }
            }
        }
    }
}
