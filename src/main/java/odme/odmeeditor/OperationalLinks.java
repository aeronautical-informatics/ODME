package odme.odmeeditor;

import javax.swing.*;
import java.util.LinkedHashSet;

/** Rebuild the visible side of the relationship when the selection or active tab changes. */
final class OperationalLinks extends JPanel {
    private final OperationalScenarios data;
    private final Runnable changed;

    OperationalLinks(OperationalScenarios data, Runnable changed) {
        this.data = data;
        this.changed = changed;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
    }

    void showRequirements(String scenario) {
        removeAll();
        setBorder(BorderFactory.createTitledBorder("Linked requirements (optional)"));
        for (int i = 0; i < data.requirementCount(); i++) {
            addLink(i, scenario, OperationalScenarios.label(data.requirement(i)), data.scenarioIds(i).contains(scenario));
        }
        revalidate();
        repaint();
    }

    void showScenarios(int requirement) {
        removeAll();
        setBorder(BorderFactory.createTitledBorder("Linked operational scenarios (optional)"));
        var remaining = new LinkedHashSet<>(data.scenarioIds(requirement));
        for (int i = 0; i < data.size(); i++) {
            var item = data.get(i);
            String id = item.path("id").asText();
            addLink(requirement, id, OperationalScenarios.label(item), remaining.remove(id));
        }
        for (String id : remaining) addLink(requirement, id, data.scenarioLabel(id), true);
        revalidate();
        repaint();
    }

    private void addLink(int requirement, String scenario, String label, boolean selected) {
        var box = new JCheckBox(label, selected);
        box.setToolTipText(label);
        box.addActionListener(e -> {
            data.setLinked(requirement, scenario, box.isSelected());
            changed.run();
        });
        add(box);
    }
}
