package odme.sampling;

import javax.swing.JComboBox;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.Window;

/** Shared advanced settings for CSV export and automatic scenario generation. */
public final class SamplingOptionsPanel extends JPanel {
    private final JToggleButton advanced = new JToggleButton("Advanced");
    private final JComboBox<String> fallback = new JComboBox<>(new String[]{
            Fallback.SKIP.displayName(), Fallback.RESAMPLE.displayName()});
    private final JLabel factorLabel = new JLabel("Attempt limit factor");
    private final JSpinner factor = new JSpinner(new SpinnerNumberModel(
            SamplingOptions.DEFAULT.attemptFactor(), 1, Integer.MAX_VALUE, 1));

    private final JSpinner rounds = repairSpinner(SamplingOptions.DEFAULT.repairRounds());
    private final JSpinner swaps = repairSpinner(SamplingOptions.DEFAULT.swapAttempts());

    private static JSpinner repairSpinner(int defaultValue) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(defaultValue, 0, Integer.MAX_VALUE, 1));
        ((JSpinner.NumberEditor) spinner.getEditor()).getTextField().setFocusLostBehavior(JFormattedTextField.PERSIST);
        return spinner;
    }

    public SamplingOptionsPanel() {
        super(new BorderLayout(0, 4));
        JPanel fields = new JPanel(new GridLayout(0, 2, 8, 4));
        JLabel policy = new JLabel("When a sample breaks a constraint");
        policy.setLabelFor(fallback);
        factorLabel.setLabelFor(factor);
        JFormattedTextField editor = ((JSpinner.NumberEditor) factor.getEditor()).getTextField();
        editor.setFocusLostBehavior(JFormattedTextField.PERSIST);
        fields.add(policy);
        fields.add(fallback);
        fields.add(factorLabel);
        fields.add(factor);
        fields.add(new JLabel("Re-pairing rounds (T)"));
        fields.add(rounds);
        fields.add(new JLabel("Swap attempts per rejected sample (R)"));
        fields.add(swaps);
        factor.setToolTipText("Maximum fallback redraws per sample still infeasible after repair.");
        fields.setVisible(false);
        add(advanced, BorderLayout.NORTH);
        add(fields, BorderLayout.CENTER);
        advanced.addActionListener(event -> {
            fields.setVisible(advanced.isSelected());
            Window window = SwingUtilities.getWindowAncestor(this);
            if (window != null) {
                window.pack();
            }
        });
        fallback.addActionListener(event -> updateFactor());
        updateFactor();
    }

    public SamplingOptions options() throws java.text.ParseException {
        if (fallback.getSelectedIndex() == 1) {
            factor.commitEdit();
        }
        rounds.commitEdit();
        swaps.commitEdit();
        return new SamplingOptions(fallback.getSelectedIndex() == 0 ? Fallback.SKIP : Fallback.RESAMPLE,
                (Integer) factor.getValue(), (Integer) rounds.getValue(), (Integer) swaps.getValue());
    }

    public void setControlsEnabled(boolean enabled) {
        rounds.setEnabled(enabled);
        swaps.setEnabled(enabled);
        advanced.setEnabled(enabled);
        fallback.setEnabled(enabled);
        updateFactor();
    }

    private void updateFactor() {
        boolean enabled = fallback.isEnabled() && fallback.getSelectedIndex() == 1;
        factor.setEnabled(enabled);
        factorLabel.setEnabled(enabled);
    }
}
