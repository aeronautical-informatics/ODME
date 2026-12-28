package odme.odmeeditor;

import com.fasterxml.jackson.databind.ObjectMapper;
import odme.odmeeditor.PairExclusions.Key;
import odme.odmeeditor.PairwiseCoveragePanel.Pairs;
import odme.sampling.PairwiseCoverage;
import odme.sampling.PairwiseCoverage.Combination;
import odme.sampling.PairwiseCoverage.Result;
import odme.sampling.PairwiseCoverage.Variable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PairExclusionsTest {
    @TempDir Path project;
    private static final Key AB = new Key("Root/A", "Root/B");

    private Variable axis(String name) {
        return new Variable("Root/" + name, "boolean", name, 0, 1, List.of("false", "true"));
    }

    private Result result() {
        var samples = List.of(Map.of("A", 0d, "B", 0d, "C", 0d), Map.of("A", 0d, "B", 0d, "C", 1d),
                Map.of("A", 1d, "B", 1d, "C", 0d), Map.of("A", 1d, "B", 1d, "C", 1d));
        return PairwiseCoverage.calculate(List.of(new Combination(
                List.of(axis("A"), axis("B"), axis("C")), List.of(), samples)), 10, 0);
    }

    @Test
    void fullHeightShowsTwelveRowsAndExclusionNeedsNoSelection() throws Exception {
        Files.writeString(project.resolve("Demo.xml"), "<Root><A> </A></Root>");
        var context = new StructuralCoverageSupport.CoverageContext("Demo", project, List.of(), List.of(), List.of());
        var coverage = DatasetCoverage.load(context);
        var axes = java.util.stream.IntStream.range(0, 14).mapToObj(i -> axis("P" + i)).toList();
        var result = PairwiseCoverage.calculate(List.of(new Combination(axes, List.of(), List.of())), 10, 0);
        var view = new PairwiseView(result, PairExclusions.load(project));
        SwingUtilities.invokeAndWait(() -> {
            var panel = new PairwiseCoveragePanel(coverage);
            var split = (JSplitPane) region(panel, BorderLayout.CENTER);
            var top = (JPanel) split.getTopComponent();
            var scroll = (JScrollPane) region(top, BorderLayout.CENTER);
            var table = (JTable) scroll.getViewport().getView();
            scroll.setColumnHeaderView(table.getTableHeader());
            panel.setSize(1240, 700);
            panel.doLayout();
            panel.display(view);
            split.doLayout();
            top.doLayout();
            scroll.doLayout();
            assertThat(((JLabel) region(top, BorderLayout.NORTH)).getText()).isEqualTo("91 pairs, weakest first");
            assertThat(scroll.getViewport().getHeight()).isGreaterThanOrEqualTo(12 * table.getRowHeight());
            table.clearSelection();
            var controls = (JPanel) region((JPanel) region(panel, BorderLayout.NORTH), BorderLayout.NORTH);
            assertThat(java.util.Arrays.stream(controls.getComponents())
                    .anyMatch(c -> c instanceof JButton b && b.getText().startsWith("Exclude pair") && b.isEnabled()))
                    .isTrue();
            var form = new ExcludedPairsPanel.Form(view, null, null, null);
            assertThat(form.first.getItemCount()).isEqualTo(14);
            assertThat(form.second.getItemCount()).isEqualTo(13);
        });
    }

    private static java.awt.Component region(JPanel panel, String position) {
        return ((BorderLayout) panel.getLayout()).getLayoutComponent(position);
    }

    @Test
    void chooseAnyPairAndRejectReversedDuplicates() throws Exception {
        var all = result();
        var view = new PairwiseView(all, PairExclusions.exclude(project, AB, "Reviewed"));
        var selected = view.counted().pairs().get(0);
        SwingUtilities.invokeAndWait(() -> {
            var form = new ExcludedPairsPanel.Form(view, selected, null, null);
            assertThat(form.first.getItemCount()).isEqualTo(all.parameters().size());
            assertThat(form.first.getSelectedItem()).isEqualTo(selected.first().path());
            assertThat(form.second.getSelectedItem()).isEqualTo(selected.second().path());
            assertThat(form.ok.isEnabled()).isFalse();
            form.reason.setText("   ");
            assertThat(form.ok.isEnabled()).isFalse();
            form.reason.setText("Outside scope");
            assertThat(form.ok.isEnabled()).isTrue();
            form.first.setSelectedItem("Root/B");
            assertThat(form.second.getItemCount()).isEqualTo(2);
            for (int i = 0; i < 2; i++) assertThat(form.second.getItemAt(i)).isNotEqualTo("Root/B");
            form.second.setSelectedItem("Root/A");
            assertThat(form.key()).isEqualTo(AB);
            assertThat(form.warning.getText()).contains("already excluded");
            assertThat(form.ok.isEnabled()).isFalse();
            form.second.setSelectedItem("Root/C");
            assertThat(form.ok.isEnabled()).isTrue();
            assertThat(form.second.getToolTipText()).isEqualTo("Root/C");
            assertThat(form.key()).isEqualTo(new Key("Root/C", "Root/B"));
            var edit = new ExcludedPairsPanel.Form(view, null, AB, "Reviewed");
            assertThat(edit.key()).isEqualTo(AB);
            assertThat(edit.ok.getText()).isEqualTo("Save");
            assertThat(edit.ok.isEnabled()).isTrue();
            var unselected = new ExcludedPairsPanel.Form(view, null, null, null);
            assertThat(unselected.key()).isNotNull();
        });
        var labels = PairwiseView.parameterLabels(List.of("A/Sky/height", "B/Sky/height"));
        assertThat(labels.values()).doesNotHaveDuplicates();
    }

    @Test
    void onlyCountedPairsContributeToTheTotals() throws Exception {
        var all = result();
        var view = new PairwiseView(all, PairExclusions.exclude(project, AB, "Reviewed"));
        assertThat(all.covered()).isEqualTo(10);
        assertThat(view.counted().covered()).isEqualTo(8);
        assertThat(view.counted().gaps()).isZero();
        assertThat(view.counted().reachable()).isEqualTo(8);
        assertThat(view.counted().percent()).isEqualTo(100.0);
        assertThat(view.counted().pairs()).containsExactlyElementsOf(all.pairs().subList(1, 3));
        assertThat(view.exclusionNotice()).contains("1 pair excluded");
    }

    @Test
    void excludedTableUsesShortNamesAndFullTooltipsEvenForRetiredPaths() throws Exception {
        PairExclusions.exclude(project, AB, "Reviewed");
        var retired = new Key("Root/EgoAC/altitude", "Root/IntruderAC/altitude");
        var view = new PairwiseView(result(), PairExclusions.exclude(project, retired, "Retired"));
        SwingUtilities.invokeAndWait(() -> {
            var panel = new ExcludedPairsPanel(view.exclusions(), null, null);
            var scroll = (JScrollPane) ((BorderLayout) panel.getLayout()).getLayoutComponent(BorderLayout.CENTER);
            var table = (JTable) scroll.getViewport().getView();
            var pairs = new Pairs(view, false);
            assertThat(table.getValueAt(0, 0)).isEqualTo(pairs.getValueAt(2, 0)).isEqualTo("A");
            assertThat(table.getValueAt(0, 1)).isEqualTo("B");
            assertThat(table.getValueAt(1, 0)).isEqualTo("EgoAC / altitude");
            assertThat(table.getValueAt(1, 1)).isEqualTo("IntruderAC / altitude");
            assertThat(table.getValueAt(1, 2).toString()).contains("Not in the current model");
            table.moveColumn(1, 0);
            assertThat(tooltip(table, 0, 0)).isEqualTo(AB.second());
            assertThat(tooltip(table, 1, 1)).isEqualTo(retired.first());
        });
    }

    private String tooltip(JTable table, int row, int column) {
        var cell = table.getCellRect(row, column, true);
        return table.getToolTipText(new MouseEvent(table, MouseEvent.MOUSE_MOVED, 0, 0,
                cell.x + 1, cell.y + 1, 0, false));
    }

    @Test
    void summaryAndReportOnlyIncludeUnreachableCellsOfCountedPairs() throws Exception {
        var domain = new Combination(List.of(axis("A"), axis("B"), axis("C")),
                List.of(new PairwiseCoverage.Rule("@A + @B <= 1", "@A + @B <= 1")), List.of());
        var all = PairwiseCoverage.calculate(List.of(domain), 10, 0);
        var ac = new Key("Root/A", "Root/C");
        assertUnreachable(new PairwiseView(all, PairExclusions.load(project)), 1);
        assertUnreachable(new PairwiseView(all, PairExclusions.exclude(project, ac, "All reachable")), 1);
        assertUnreachable(new PairwiseView(all, PairExclusions.exclude(project, AB, "One unreachable")), 0);
        assertUnreachable(new PairwiseView(all, PairExclusions.remove(project, ac)), 0);
        assertThat(all.unreachable()).isOne();
    }

    private void assertUnreachable(PairwiseView view, int expected) {
        assertThat(PairwiseCoveragePanel.summaryText(view)).contains("  " + expected + " unreachable");
        assertThat(StructuralCoverageDialog.pairwiseNote(view)).contains("excludes " + expected + " unreachable cells");
    }

    @Test
    void savesEveryChangeAndPreservesTheExactReason() throws Exception {
        assertThat(PairExclusions.load(project).reasons()).isEmpty();
        String reason = "Überprüft: \"nicht relevant\"\nZweite Zeile";
        PairExclusions.exclude(project, AB, reason);
        assertThat(PairExclusions.load(project).reasons()).containsEntry(AB, reason);
        PairExclusions.edit(project, AB, "Revised");
        assertThat(PairExclusions.load(project).reasons()).containsEntry(AB, "Revised");
        PairExclusions.remove(project, AB);
        assertThat(PairExclusions.load(project).reasons()).isEmpty();
    }

    @Test
    void blankOrMissingReasonsAreReportedAndNeverApplied() throws Exception {
        assertThat(PairExclusions.validReason(" \n\t")).isFalse();
        assertThatThrownBy(() -> PairExclusions.exclude(project, AB, "  ")).isInstanceOf(IllegalArgumentException.class);
        assertThat(project.resolve("coverage.json")).doesNotExist();
        Files.writeString(project.resolve("coverage.json"), """
                {"excludedPairs":[{"first":"Root/A","second":"Root/B","reason":" "},
                                  {"first":"Root/A","second":"Root/C"}]}
                """);
        var settings = PairExclusions.load(project);
        assertThat(settings.warnings()).hasSize(2);
        assertThat(settings.reasons()).isEmpty();
        assertThat(new PairwiseView(result(), settings).counted()).isEqualTo(result());
    }

    @Test
    void orderDoesNotMatterAndDuplicatesAreRejected() throws Exception {
        Files.writeString(project.resolve("coverage.json"), """
                {"excludedPairs":[{"first":"Root/B","second":"Root/A","reason":"Reviewed"}]}
                """);
        var view = new PairwiseView(result(), PairExclusions.load(project));
        assertThat(view.counted().pairs()).hasSize(2);
        assertThatThrownBy(() -> PairExclusions.exclude(project, AB, "Again")).isInstanceOf(IllegalArgumentException.class);
        assertThat(PairExclusions.load(project).reasons()).containsOnlyKeys(AB);
    }

    @Test
    void excludingAndRestoringKeepsTheOriginalUnreachableCells() throws Exception {
        var domain = new Combination(List.of(axis("A"), axis("B")), List.of(
                new PairwiseCoverage.Rule("@A + @B <= 1", "@A + @B <= 1")), List.of());
        var all = PairwiseCoverage.calculate(List.of(domain), 2, 0);
        var original = all.pairs().get(0);
        assertThat(original.unreachable()).isOne();
        var view = new PairwiseView(all, PairExclusions.exclude(project, AB, "Out of scope"));
        assertThat(view.ordered().get(0)).isSameAs(original);
        assertThat(view.ordered().get(0).cell(1, 1).reason()).isEqualTo("@A + @B <= 1");
        assertThat(view.counted().reachable()).isZero();
        assertThat(new PairwiseView(all, PairExclusions.remove(project, AB)).counted()).isEqualTo(all);
    }

    @Test
    void absentPairIsRetainedAndMarkedWithoutChangingCoverage() throws Exception {
        var missing = new Key("Root/A", "Retired/X");
        PairExclusions.exclude(project, missing, "Previously reviewed");
        var view = new PairwiseView(result(), PairExclusions.load(project));
        assertThat(view.counted()).isEqualTo(result());
        assertThat(view.exclusionNotice()).isEmpty();
        assertThat(view.exclusions()).hasSize(1);
        assertThat(view.exclusions().get(0).status()).isEqualTo("Not in the current model");
        assertThat(PairExclusions.load(project).reasons()).containsKey(missing);
    }

    @Test
    void preservesUnknownKeysAndNeverOverwritesDamagedSettings() throws Exception {
        var file = project.resolve("coverage.json");
        Files.writeString(file, """
                {"other":42,"excludedPairs":[{"first":"Root/A","second":"Root/B","reason":"Old","tag":"keep"}]}
                """);
        PairExclusions.edit(project, AB, "New");
        var tree = new ObjectMapper().readTree(file.toFile());
        assertThat(tree.path("other").asInt()).isEqualTo(42);
        assertThat(tree.at("/excludedPairs/0/tag").asText()).isEqualTo("keep");
        Files.writeString(file, "{broken");
        assertThatThrownBy(() -> PairExclusions.load(project)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> PairExclusions.remove(project, AB)).isInstanceOf(IOException.class);
        assertThat(Files.readString(file)).isEqualTo("{broken");
    }

    @Test
    void detailsAndNoteShowWhatExcludingTheWeakestPairChanges() throws Exception {
        var all = result();
        var before = new PairwiseView(all, PairExclusions.load(project));
        assertThat(before.allPairsNote()).isEmpty();
        assertThat(before.counted()).isEqualTo(all);
        var view = new PairwiseView(all, PairExclusions.exclude(project, AB, "Independent functions"));
        var main = new Pairs(view, false);
        assertThat(main.getValueAt(2, 5)).isEqualTo("Excluded");
        var details = new Pairs(view, true);
        assertThat(details.getRowCount()).isEqualTo(3);
        assertThat(details.getValueAt(0, 6)).isEqualTo("Counted");
        assertThat(details.getValueAt(2, 5)).isEqualTo(50.0);
        assertThat(details.getValueAt(2, 6)).isEqualTo("Excluded");
        assertThat(details.getValueAt(2, 7)).isEqualTo("Independent functions");
        assertThat(view.allPairsNote()).contains("all 3 pairs", "1 excluded", "83.3%");
        SwingUtilities.invokeAndWait(() -> {
            var panel = PairwiseCoveragePanel.details(view);
            var layout = (BorderLayout) panel.getLayout();
            var scroll = (JScrollPane) layout.getLayoutComponent(BorderLayout.CENTER);
            var table = (JTable) scroll.getViewport().getView();
            table.getRowSorter().toggleSortOrder(5);
            assertThat(table.getValueAt(2, 6)).isEqualTo("Excluded");
            assertThat(table.getValueAt(2, 7)).isEqualTo("Independent functions");
        });
    }
}
