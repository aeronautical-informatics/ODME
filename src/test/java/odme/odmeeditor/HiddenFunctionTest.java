package odme.odmeeditor;

import odme.core.EditorContext;
import odme.odmeeditor.StructuralCoverageSupport.CoverageContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HiddenFunctionTest {
    @TempDir Path temp;

    private static List<String> buttons(Container panel) {
        var names = new ArrayList<String>();
        boolean separator = true;
        for (Component component : panel.getComponents()) {
            if (component instanceof JSeparator) {
                assertThat(separator).as("leading or repeated separator").isFalse();
                separator = true;
            } else if (component instanceof JButton button) {
                assertThat(button.getActionListeners()).as(button.getText()).isNotEmpty();
                names.add(button.getText());
                separator = false;
            }
        }
        assertThat(separator).as("trailing separator").isFalse();
        return names;
    }

    @Test
    void scenarioToolbarKeepsActionsInOrderAndRestoresCartesianInPlace() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var scenarios = new ScenarioList();
            var expected = new ArrayList<>(List.of("Automatic Scenario Generation", "Delete Selected",
                    "Delete Generated", "Refresh Scenario List", "Estimate Coverage", "Assign Dataset…",
                    "Dataset Report", "Validate Scenarios"));
            assertThat(buttons(scenarios.createToolbar())).isEqualTo(expected);
            HiddenFunction.CARTESIAN_SCENARIO_GENERATION.showForTest(() -> {
                expected.add(1, "Cartesian Scenario Generation");
                assertThat(buttons(scenarios.createToolbar())).isEqualTo(expected);
            });
        });
    }

    @Test
    void oddManagerKeepsExportsAndRestoresLhsBeforeDelete() throws Exception {
        var context = EditorContext.getInstance();
        String location = context.getFileLocation();
        String name = context.getProjName();
        Files.writeString(Files.createDirectory(temp.resolve("Demo")).resolve("xsdfromxml.xsd"),
                "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"/>");
        try {
            context.setFileLocation(temp.toString());
            context.setProjName("Demo");
            SwingUtilities.invokeAndWait(() -> {
                assertThat(oddButtons()).containsExactly("Save", "Export XML", "Export YAML", "Delete");
                HiddenFunction.GENERATE_LHS_TEST_CASES.showForTest(() ->
                        assertThat(oddButtons()).containsExactly("Save", "Export XML", "Export YAML",
                                "Generate LHS Test Cases", "Delete"));
            });
        } finally {
            context.setFileLocation(location);
            context.setProjName(name);
        }
    }

    private static List<String> oddButtons() {
        return buttons((JPanel) new ODDManager("ODD Manager").getComponent(0));
    }

    @Test
    void coverageMapIsDirectUnlessTheAdvancedViewsAreRestored() throws Exception {
        var context = new CoverageContext("Demo", temp, List.of(), List.of(), List.of());
        SwingUtilities.invokeAndWait(() -> {
            var tabs = new JTabbedPane();
            var select = StructuralCoverageDialog.addCoverageMap(tabs, context, List::of);
            assertThat(tabs.getTitleAt(0)).isEqualTo("Parameter Coverage Map");
            assertThat(tabs.getComponentAt(0)).isInstanceOf(CoverageMapOverviewPanel.class);
            select.accept(context);
            HiddenFunction.ADVANCED_COVERAGE_MAPS.showForTest(() -> {
                var restored = new JTabbedPane();
                var update = StructuralCoverageDialog.addCoverageMap(restored, context, List::of);
                var inner = (JTabbedPane) restored.getComponentAt(0);
                assertThat(inner.getTabCount()).isEqualTo(3);
                assertThat(inner.getComponentAt(0)).isInstanceOf(CoverageMapOverviewPanel.class);
                assertThat(inner.getComponentAt(1)).isInstanceOf(KernelCoverageMapOverviewPanel.class);
                assertThat(inner.getComponentAt(2)).isInstanceOf(ParameterCoverageMapPanel.class);
                update.accept(context);
            });
        });
    }

    @Test
    void rightPaneHasOneDividerBetweenEachVisibleSection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var variables = new JPanel();
            var distribution = new JPanel();
            var behaviour = new JPanel();
            var intra = new JPanel();
            var inter = new JPanel();
            var tabs = new JTabbedPane();
            var root = new PanelSplitor().rightPane(variables, distribution, behaviour, intra, inter, tabs);
            JSplitPane current = root;
            for (var section : List.of(tabs, inter, intra, behaviour)) {
                assertThat(current.getBottomComponent()).isSameAs(section);
                if (section != behaviour) current = (JSplitPane) current.getTopComponent();
            }
            assertThat(current.getTopComponent()).isSameAs(variables);
            assertThat(distribution.getParent()).isNull();
        });
    }
}
