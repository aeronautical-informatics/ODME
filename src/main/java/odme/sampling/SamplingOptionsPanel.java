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
        factor.setToolTipText("Maximum attempts per combination: the larger of 1,000 and factor × requested samples.");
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
        return new SamplingOptions(fallback.getSelectedIndex() == 0 ? Fallback.SKIP : Fallback.RESAMPLE,
                (Integer) factor.getValue());
    }

    public void setControlsEnabled(boolean enabled) {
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
