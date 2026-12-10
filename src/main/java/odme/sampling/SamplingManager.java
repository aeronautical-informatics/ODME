package odme.sampling;

import odme.sampling.distribution.DistributionSampling;
import odme.sampling.model.Parameter;
import odme.sampling.model.Scenario;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Orchestrates constrained Latin Hypercube Sampling and CSV export.
 */
public class SamplingManager {

    private final ScenarioParser parser = new ScenarioParser();
    private final LatinHypercubeSampler sampler;
    private final Random distributionRandom;
    private final ConstraintEvaluator evaluator = new ConstraintEvaluator();
    private final CurrentModelScenarioBuilder currentModelBuilder = new CurrentModelScenarioBuilder();

    public SamplingManager() {
        this(new LatinHypercubeSampler());
    }

    public SamplingManager(long seed) {
        this(new LatinHypercubeSampler(seed));
    }

    private SamplingManager(LatinHypercubeSampler sampler) {
        this.sampler = sampler;
        // Keep distribution draws independent of the LHS permutation stream.
        distributionRandom = new Random(new java.util.SplittableRandom(sampler.getSeed()).nextLong());
    }

    public long getSeed() {
        return sampler.getSeed();
    }

    public void generateSamples(String yamlFilePath, int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamples(yamlFilePath, numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    public SamplingResult generateSamples(String yamlFilePath, int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(parser.parse(yamlFilePath), numberOfSamples, outputCsvPath, true, options);
    }

    public void generateSamplesforDomainModel(String yamlFilePath, int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamplesforDomainModel(yamlFilePath, numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    public SamplingResult generateSamplesforDomainModel(String yamlFilePath, int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(parser.parse(yamlFilePath), numberOfSamples, outputCsvPath, false, options);
    }

    public void generateSamplesForCurrentModel(int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamplesForCurrentModel(numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    public SamplingResult generateSamplesForCurrentModel(int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(currentModelBuilder.buildFromCurrentContext(), numberOfSamples, outputCsvPath, false, options);
    }

    void generateSamplesForCurrentModel(Path workingDir, String modelName, int numberOfSamples, String outputCsvPath) throws Exception {
        generateSamplesForCurrentModel(workingDir, modelName, numberOfSamples, outputCsvPath, SamplingOptions.DEFAULT);
    }

    SamplingResult generateSamplesForCurrentModel(Path workingDir, String modelName, int numberOfSamples, String outputCsvPath,
            SamplingOptions options) throws Exception {
        return export(currentModelBuilder.build(workingDir, modelName), numberOfSamples, outputCsvPath, false, options);
    }

    private SamplingResult export(Scenario scenario, int count, String path, boolean includeDistributions,
                                  SamplingOptions options) throws Exception {
        SamplingResult result = generateSampleRows(scenario, count, includeDistributions, options);
        writeToCsv(result.rows(), outputParameters(scenario, includeDistributions), path);
        return result;
    }

    private List<Parameter> outputParameters(Scenario scenario, boolean includeDistributions) {
        return scenario.getParameters().stream()
                .filter(parameter -> includeInOutput(parameter, includeDistributions)).toList();
    }

    public List<Map<String, String>> generateSampleRows(Scenario scenario, int numberOfSamples,
                                                        boolean includeDistributionParameters) throws Exception {
        return new ArrayList<>(generateSampleRows(scenario, numberOfSamples, includeDistributionParameters,
                SamplingOptions.DEFAULT).rows());
    }

    public SamplingResult generateSampleRows(Scenario scenario, int numberOfSamples,
                                             boolean includeDistributionParameters, SamplingOptions options) {
        Objects.requireNonNull(options, "options");
        if (numberOfSamples <= 0) {
            throw new IllegalArgumentException("Number of samples must be positive.");
        }

        List<Parameter> outputParameters = outputParameters(scenario, includeDistributionParameters);
        List<String> constraints = scenario.getConstraint() == null
                ? List.of()
                : scenario.getConstraint().stream()
                        .filter(Objects::nonNull)
                        .filter(constraint -> !constraint.trim().isEmpty())
                        .toList();
        validateConstraints(scenario, outputParameters, constraints);

        if (outputParameters.isEmpty()) {
            throw new IllegalStateException("No sampleable or exportable parameters were found.");
        }
        List<Parameter> sampledParameters = outputParameters.stream()
                .filter(parameter -> isSampledParameter(parameter, includeDistributionParameters))
                .collect(Collectors.toList());

        boolean resample = !constraints.isEmpty() && options.fallback() == Fallback.RESAMPLE;
        // The report stores attempts as an int. Widen before multiplying to avoid wraparound.
        int limit = resample
                ? (int) Math.min(Integer.MAX_VALUE, Math.max(1000L, (long) options.attemptFactor() * numberOfSamples))
                : numberOfSamples;
        List<Map<String, String>> rows = new ArrayList<>();
        int attempts = 0;
        long batchSize = Math.max(numberOfSamples, 16);
        while (attempts < limit && rows.size() < numberOfSamples) {
            long desired = resample ? Math.max(2L * (numberOfSamples - rows.size()), batchSize) : numberOfSamples;
            int count = (int) Math.min(desired, limit - attempts);
            for (double[] point : generateNormalizedBatch(sampledParameters.size(), count)) {
                SampleRow row = buildSampleRow(outputParameters, sampledParameters, point);
                attempts++;
                if (satisfiesAllConstraints(constraints, row.constraintValues())) {
                    rows.add(row.csvValues());
                    if (rows.size() == numberOfSamples) {
                        break;
                    }
                }
            }
            batchSize = Math.min(batchSize * 2, Math.max(4L * numberOfSamples, 32));
        }
        return new SamplingResult(rows, new SamplingReport(numberOfSamples, rows.size(),
                attempts - rows.size(), attempts, options.fallback()));
    }

    private void validateConstraints(Scenario scenario, List<Parameter> outputParameters, List<String> constraints) {
        if (constraints.isEmpty()) {
            return;
        }
        Set<String> variableNames = outputParameters.stream()
                .filter(parameter -> switch (normalizeType(parameter)) {
                    case "int", "float", "double", "distribution", "boolean" -> true;
                    default -> false;
                })
                .map(Parameter::getName)
                .collect(Collectors.toSet());
        for (String constraint : constraints) {
            evaluator.validate(constraint, variableNames, scenario.getConstraintSourceText(constraint));
        }
    }

    private boolean includeInOutput(Parameter parameter, boolean includeDistributionParameters) {
        return includeDistributionParameters || !"distribution".equals(normalizeType(parameter));
    }

    private boolean isSampledParameter(Parameter parameter, boolean includeDistributionParameters) {
        return switch (normalizeType(parameter)) {
            case "int", "float", "double", "boolean" -> true;
            case "distribution" -> includeDistributionParameters;
            case "categorical" -> hasCategoricalOptions(parameter.getOptions());
            default -> false;
        };
    }

    private List<double[]> generateNormalizedBatch(int dimensions, int count) {
        if (dimensions <= 0) {
            List<double[]> emptyRows = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                emptyRows.add(new double[0]);
            }
            return emptyRows;
        }
        return sampler.generateNormalizedSamples(dimensions, count);
    }

    private SampleRow buildSampleRow(List<Parameter> outputParameters,
                                     List<Parameter> sampledParameters,
                                     double[] normalizedSample) {
        Map<String, String> csvValues = new LinkedHashMap<>();
        Map<String, Double> constraintValues = new LinkedHashMap<>();
        int sampledIndex = 0;

        for (Parameter parameter : outputParameters) {
            String type = normalizeType(parameter);
            switch (type) {
                case "int", "float", "double" -> {
                    double sampledValue = scaleNumeric(normalizedSample[sampledIndex++], parameter);
                    csvValues.put(parameter.getName(), formatNumericForCsv(type, sampledValue));
                    constraintValues.put(parameter.getName(), sampledValue);
                }
                case "distribution" -> {
                    double sampledValue = sampleDistribution(parameter);
                    sampledIndex++;
                    csvValues.put(parameter.getName(), Double.toString(sampledValue));
                    constraintValues.put(parameter.getName(), sampledValue);
                }
                case "categorical" -> {
                    List<String> options = parameter.getOptions();
                    String categoricalValue;
                    if (hasCategoricalOptions(options)) {
                        double designValue = normalizedSample[sampledIndex++];
                        int optionIndex = (int) IntegerMapping.toInteger(designValue, 0, options.size() - 1);
                        categoricalValue = options.get(optionIndex);
                    } else {
                        categoricalValue = defaultString(parameter.getDefaultValue(), "");
                    }
                    csvValues.put(parameter.getName(), categoricalValue);
                }
                case "boolean" -> {
                    long sampledValue = IntegerMapping.toInteger(normalizedSample[sampledIndex++], 0, 1);
                    csvValues.put(parameter.getName(), Boolean.toString(sampledValue == 1));
                    constraintValues.put(parameter.getName(), (double) sampledValue);
                }
                default -> csvValues.put(parameter.getName(), defaultString(parameter.getDefaultValue(), ""));
            }
        }

        if (sampledIndex != sampledParameters.size()) {
            throw new IllegalStateException("Sample generation drifted from the parameter definition order.");
        }

        return new SampleRow(csvValues, constraintValues);
    }

    private boolean satisfiesAllConstraints(List<String> constraints, Map<String, Double> constraintValues) {
        for (String constraint : constraints) {
            if (!evaluator.evaluate(constraint, constraintValues)) {
                return false;
            }
        }
        return true;
    }

    private double scaleNumeric(double normalizedValue, Parameter parameter) {
        if ("int".equals(normalizeType(parameter))) {
            return IntegerMapping.toInteger(normalizedValue, parameter.getMin(), parameter.getMax());
        }
        return parameter.getMin() + normalizedValue * (parameter.getMax() - parameter.getMin());
    }

    private double sampleDistribution(Parameter parameter) {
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

    private boolean hasCategoricalOptions(List<String> options) {
        return options != null && !options.isEmpty();
    }

    private String formatNumericForCsv(String type, double value) {
        if ("int".equals(type)) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    private String normalizeType(Parameter parameter) {
        return parameter.getType() == null ? "" : parameter.getType().toLowerCase(Locale.ROOT);
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private void writeToCsv(List<Map<String, String>> samples, List<Parameter> outputParameters, String outputCsvPath)
            throws IOException {
        try (PrintWriter writer = new PrintWriter(new FileWriter(outputCsvPath, StandardCharsets.UTF_8))) {
            List<String> headers = outputParameters.stream()
                    .map(Parameter::getName)
                    .collect(Collectors.toList());
            writer.println(String.join(",", headers));

            for (Map<String, String> sample : samples) {
                List<String> row = outputParameters.stream()
                        .map(parameter -> escapeCsv(sample.getOrDefault(parameter.getName(), "")))
                        .collect(Collectors.toList());
                writer.println(String.join(",", row));
            }
        }
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private record SampleRow(Map<String, String> csvValues, Map<String, Double> constraintValues) {
    }
}
