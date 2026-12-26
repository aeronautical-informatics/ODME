package odme.odmeeditor;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Component;

final class BehaviorTreeSelector extends JPanel {
    private record Choice(String name, String suffix, boolean taken) {
        @Override public String toString() { return name + suffix; }
    }

    private final OperationalScenarios data;
    private final DynamicScenarios trees;
    private final JComboBox<Choice> box = new JComboBox<>();
    private final JLabel summary = new JLabel();
    private int current = -1;

    BehaviorTreeSelector(OperationalScenarios data, DynamicScenarios trees, Runnable changed) {
        super(new BorderLayout(8, 0));
        this.data = data;
        this.trees = trees;
        setBorder(BorderFactory.createTitledBorder("Behavior tree (optional)"));
        add(box, BorderLayout.CENTER);
        add(summary, BorderLayout.EAST);
        box.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                     boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                setEnabled(!(value instanceof Choice choice && choice.taken()));
                return this;
            }
        });
        box.addActionListener(e -> {
            if (current < 0 || !(box.getSelectedItem() instanceof Choice choice) || choice.taken()) return;
            var item = data.get(current);
            if (choice.name().equals(item.path("behaviorTree").asText())) return;
            if (choice.name().isEmpty()) item.remove("behaviorTree");
            else item.put("behaviorTree", choice.name());
            showSummary(choice.name());
            changed.run();
        });
    }

    void bind(int index) {
        current = -1;
        String linked = data.get(index).path("behaviorTree").asText();
        var model = new DefaultComboBoxModel<Choice>() {
            @Override public void setSelectedItem(Object item) {
                if (item instanceof Choice choice && choice.taken()) return;
                super.setSelectedItem(item);
            }
        };
        model.addElement(new Choice("", "", false));
        for (String name : trees.names()) {
            int owner = data.treeOwner(name);
            boolean taken = owner >= 0 && owner != index;
            String suffix = taken ? " (" + data.get(owner).path("id").asText() + ")" : "";
            var choice = new Choice(name, suffix, taken);
            model.addElement(choice);
            if (name.equals(linked)) model.setSelectedItem(choice);
        }
        if (!linked.isBlank() && !trees.names().contains(linked)) {
            var missing = new Choice(linked, " (not found)", false);
            model.addElement(missing);
            model.setSelectedItem(missing);
        }
        box.setModel(model);
        showSummary(linked);
        current = index;
    }

    private void showSummary(String name) {
        summary.setText(trees.summary(name));
        summary.setToolTipText(summary.getText());
    }
}
