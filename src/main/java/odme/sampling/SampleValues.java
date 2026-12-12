package odme.sampling;

import odme.sampling.distribution.DistributionSampling;
import odme.sampling.model.Parameter;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** CSV and constraint values are two representations of the same sample. */
final class SampleValues {
    final Map<String, String> csv = new LinkedHashMap<>();
    final Map<String, Double> numeric = new LinkedHashMap<>();

    static String type(Parameter parameter) {
        return parameter.getType() == null ? "" : parameter.getType().toLowerCase(Locale.ROOT);
    }

    static boolean stratified(Parameter parameter) {
        return switch (type(parameter)) {
            case "int", "float", "double", "boolean" -> true;
            case "categorical" -> parameter.getOptions() != null && !parameter.getOptions().isEmpty();
            default -> false;
        };
    }

    void map(Parameter parameter, double u, Random random) {
        String name = parameter.getName();
        String type = type(parameter);
        if ("categorical".equals(type) && stratified(parameter)) {
            var options = parameter.getOptions();
            csv.put(name, options.get((int) IntegerMapping.toInteger(u, 0, options.size() - 1)));
            return;
        }
        if (!stratified(parameter) && !"distribution".equals(type)) {
            String value = parameter.getDefaultValue();
            csv.put(name, value == null || value.isBlank() ? "" : value);
            return;
        }
        double value = switch (type) {
            case "int" -> IntegerMapping.toInteger(u, parameter.getMin(), parameter.getMax());
            case "boolean" -> IntegerMapping.toInteger(u, 0, 1);
            case "distribution" -> sampleDistribution(parameter, random);
            default -> parameter.getMin() + u * (parameter.getMax() - parameter.getMin());
        };
        numeric.put(name, value);
        csv.put(name, switch (type) {
            case "int" -> Long.toString((long) value);
            case "boolean" -> Boolean.toString(value == 1);
            default -> Double.toString(value);
        });
    }

    private static double sampleDistribution(Parameter parameter, Random distributionRandom) {
        if ("normalDistribution".equals(parameter.getDistributionName())) {
            String[] parts = parameter.getDistributionDetails().split("___");
            double mean = Double.parseDouble(parts[0].split("=")[1]);
            double stdDev = Double.parseDouble(parts[1].split("=")[1]);
            return DistributionSampling.normalDistributionSample(mean, stdDev, 1, distributionRandom);
        }
        if ("uniformDistribution".equals(parameter.getDistributionName())) {
            String[] parts = parameter.getDistributionDetails().split("___");
            double minValue = Double.parseDouble(parts[0].split("=")[1]);
            double maxValue = Double.parseDouble(parts[1].split("=")[1]);
            return DistributionSampling.uniformDistributionSample(minValue, maxValue, distributionRandom);
        }
        throw new IllegalArgumentException("Unsupported distribution: " + parameter.getDistributionName());
    }
}
