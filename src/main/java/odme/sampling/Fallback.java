package odme.sampling;

public enum Fallback {
    SKIP, RESAMPLE;

    public String displayName() {
        return this == SKIP ? "Skip" : "Resample";
    }
}
