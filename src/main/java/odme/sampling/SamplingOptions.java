package odme.sampling;

public record SamplingOptions(Fallback fallback, int attemptFactor, int repairRounds, int swapAttempts) {
    public static final SamplingOptions DEFAULT = new SamplingOptions(Fallback.SKIP, 200);

    public SamplingOptions(Fallback fallback, int attemptFactor) {
        this(fallback, attemptFactor, 10, 100);
    }

    public SamplingOptions {
        if (repairRounds < 0 || swapAttempts < 0) {
            throw new IllegalArgumentException("Repair rounds and swap attempts must be nonnegative.");
        }
        java.util.Objects.requireNonNull(fallback, "fallback");
        if (attemptFactor < 1) {
            throw new IllegalArgumentException("Attempt limit factor must be at least 1.");
        }
    }
}
