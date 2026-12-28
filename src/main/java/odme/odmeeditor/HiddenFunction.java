package odme.odmeeditor;

/** Set a function to true here to restore its original controls. */
enum HiddenFunction {
    FEEDBACK_LOOP(false),
    EXECUTION(false),
    GENERATE_SAMPLES(false),
    GENERATE_SCENARIO_CSV(false),
    IMPORT_FROM_CAMEO(false),
    GENERATE_LHS_TEST_CASES(false),
    CARTESIAN_SCENARIO_GENERATION(false),
    ADVANCED_COVERAGE_MAPS(false),
    DISTRIBUTION_TABLE(false);

    private boolean visible;

    HiddenFunction(boolean visible) {
        this.visible = visible;
    }

    boolean isVisible() {
        return visible;
    }

    void showForTest(Runnable check) {
        boolean original = visible;
        try {
            visible = true;
            check.run();
        } finally {
            visible = original;
        }
    }
}
