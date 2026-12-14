package odme.sampling;

/**
 * Default repair uses 4 re-pairing rounds and 1000 swap attempts, as in the JAIS paper's Algorithm 1 experiments.
 */
public record SamplingOptions(Fallback fallback, int attemptFactor, int repairRounds, int swapAttempts) {
    public static final int DEFAULT_REPAIR_ROUNDS = 4;
    public static final int DEFAULT_SWAP_ATTEMPTS = 1000;
    public static final SamplingOptions DEFAULT = new SamplingOptions(Fallback.SKIP, 200);

    public SamplingOptions(Fallback fallback, int attemptFactor) {
        this(fallback, attemptFactor, DEFAULT_REPAIR_ROUNDS, DEFAULT_SWAP_ATTEMPTS);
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
