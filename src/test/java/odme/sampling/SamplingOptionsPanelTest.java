package odme.sampling;

import org.junit.jupiter.api.Test;

import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.text.ParseException;

import static org.junit.jupiter.api.Assertions.*;

class SamplingOptionsPanelTest {
    @Test
    void advancedStartsCollapsedAndOnlyResampleUsesTheFactor() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var panel = new SamplingOptionsPanel();
            var toggle = (JToggleButton) panel.getComponent(0);
            var fields = (JPanel) panel.getComponent(1);
            var fallback = (JComboBox<?>) fields.getComponent(1);
            var factor = (JSpinner) fields.getComponent(3);
            assertFalse(fields.isVisible());
            assertEquals(SamplingOptions.DEFAULT, assertDoesNotThrow(panel::options));
            toggle.doClick();
            assertTrue(fields.isVisible());
            assertFalse(factor.isEnabled());
            var rounds = (JSpinner) fields.getComponent(5);
            var swaps = (JSpinner) fields.getComponent(7);
            assertTrue(rounds.isEnabled() && swaps.isEnabled());
            rounds.setValue(0);
            swaps.setValue(9);
            assertEquals(new SamplingOptions(Fallback.SKIP, 200, 0, 9), assertDoesNotThrow(panel::options));
            assertThrows(IllegalArgumentException.class, () -> new SamplingOptions(Fallback.SKIP, 200, -1, 0));
            assertThrows(IllegalArgumentException.class, () -> new SamplingOptions(Fallback.SKIP, 200, 0, -1));
            fallback.setSelectedItem("Resample");
            assertTrue(factor.isEnabled());
            var editor = ((JSpinner.NumberEditor) factor.getEditor()).getTextField();
            editor.setText("0");
            assertThrows(ParseException.class, panel::options);
            editor.setText("17");
            assertEquals(new SamplingOptions(Fallback.RESAMPLE, 17, 0, 9), assertDoesNotThrow(panel::options));
            panel.setControlsEnabled(false);
            assertFalse(factor.isEnabled());
            panel.setControlsEnabled(true);
            assertTrue(factor.isEnabled());
            fallback.setSelectedItem("Skip");
            assertFalse(factor.isEnabled());
        });
    }
}
