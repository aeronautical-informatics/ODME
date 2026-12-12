package odme.sampling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mariuszgromada.math.mxparser.Argument;
import org.mariuszgromada.math.mxparser.Expression;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.Reference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ConditionalEvaluationTest {
    private static final Pattern NATIVE_IF = Pattern.compile("\\biff?\\s*\\(", Pattern.CASE_INSENSITIVE);
    private static final List<String> NAMES = List.of("x", "y", "rainIntensity", "luminosity", "den");

    static Stream<Arguments> conditionals() throws Exception {
        var input = Objects.requireNonNull(ConditionalEvaluationTest.class.getResourceAsStream("conditionals.tsv"));
        try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            return reader.lines().filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .map(line -> line.split("\\t", -1)).map(pair -> Arguments.of(pair[0], pair[1])).toList().stream();
        }
    }

    @ParameterizedTest
    @MethodSource("conditionals")
    void agreesWithNativeConditional(String source, String reference) {
        var compiled = new ConstraintEvaluator().compile(source, source, Set.copyOf(NAMES));
        String emitted = compiled.expression().getExpressionString();
        assertFalse(NATIVE_IF.matcher(emitted).find(), emitted);
        var arguments = NAMES.stream().map(name -> new Argument(name, 0.0)).toArray(Argument[]::new);
        var original = new Expression(reference, arguments);
        assertTrue(original.checkSyntax(), original::getErrorMessage);
        var random = new Random(42);
        Map<String, Double> values = new LinkedHashMap<>();
        for (int i = 0; i < 100_000; i++) {
            values.put("x", i % 11 == 0 ? 0.5 : random.nextDouble());
            values.put("y", i % 13 == 0 ? 0.5 : random.nextDouble());
            values.put("rainIntensity", i % 7 == 0 ? 5.0 : 10 * random.nextDouble());
            values.put("luminosity", i % 5 == 0 ? 1000.0 : 2000 * random.nextDouble());
            values.put("den", i % 3 == 0 ? 0.0 : random.nextDouble());
            for (Argument argument : arguments) {
                argument.setArgumentValue(values.get(argument.getArgumentName()));
            }
            assertEquals(original.calculate() == 1.0, compiled.matches(values), values::toString);
        }
    }

    @Test
    void directParserFunctionsCannotReintroduceNativeConditionals() {
        var evaluator = new ConstraintEvaluator();
        for (String source : List.of("iff(@x > 0, 1; @x <= 0, 0)", "1 && if(@x,1,0)")) {
            assertThrows(IllegalArgumentException.class, () -> evaluator.validate(source, Set.of("x")));
        }
    }

    @Test
    void retainedHeapAfterThreeMillionEvaluations(@TempDir Path directory) throws Exception {
        // Isolate live heap from Surefire, JaCoCo and tests that deliberately run the leaking reference.
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Path log = directory.resolve("heap-check.log");
        Process process = new ProcessBuilder(java, "-Xmx128m", "-cp", classpath, HeapCheck.class.getName())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(5, TimeUnit.MINUTES), "Heap check timed out");
            String output = Files.readString(log);
            assertEquals(0, process.exitValue(), output);
            System.out.print(output);
        } finally {
            process.destroyForcibly();
        }
    }

    public static final class HeapCheck {
        public static void main(String[] args) {
            String source = "if (@x > 0.5) then (@y < 0.5) else true";
            var compiled = new ConstraintEvaluator().compile(source, source, Set.of("x", "y"));
            var low = Map.of("x", 0.25, "y", 0.75);
            var high = Map.of("x", 0.75, "y", 0.75);
            int accepted = 0;
            for (int i = 0; i < 3_000_000; i++) {
                if (compiled.matches((i & 1) == 0 ? low : high)) {
                    accepted++;
                }
            }
            assertEquals(1_500_000, accepted);
            System.gc();
            long used = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            System.out.printf("Heap after 3,000,000 evaluations and GC: %,d bytes%n", used);
            assertTrue(used < 50_000_000L, () -> "Retained bytes: " + used);
            Reference.reachabilityFence(compiled);
        }
    }
}
