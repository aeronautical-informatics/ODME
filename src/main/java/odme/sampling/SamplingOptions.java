package odme.sampling;

public record SamplingOptions(Fallback fallback, int attemptFactor) {
    public static final SamplingOptions DEFAULT = new SamplingOptions(Fallback.SKIP, 200);

    public SamplingOptions {
        java.util.Objects.requireNonNull(fallback, "fallback");
        if (attemptFactor < 1) {
            throw new IllegalArgumentException("Attempt limit factor must be at least 1.");
        }
    }
}
