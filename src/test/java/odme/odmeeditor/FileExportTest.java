package odme.odmeeditor;

import odme.controller.MenuController;
import odme.sampling.ScenarioParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.KeyStroke;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FileExportTest {
    @TempDir Path temp;
    private final List<String> errors = new ArrayList<>();
    private final List<Path> saved = new ArrayList<>();

    private FileExport exporter(Path selected, boolean replace) {
        return new FileExport(name -> selected, path -> replace, saved::add, errors::add);
    }

    @Test
    void successSeesCompleteTextAndXmlBytesAtTheDestination() throws Exception {
        Path csv = temp.resolve("data.csv");
        String text = "temperature,23\u00b0\n".repeat(1500);
        new FileExport(name -> csv, path -> true, path -> {
            assertThat(path).isEqualTo(csv);
            try {
                assertThat(Files.readString(path)).isEqualTo(text);
            } catch (IOException ex) {
                throw new AssertionError(ex);
            }
            saved.add(path);
        }, errors::add).save("data.csv", FileExport.utf8(text));
        Path source = temp.resolve("xmlforxsd.xml");
        byte[] bytes = {(byte) 0xff, (byte) 0xfe, '<', 0, 'x', 0, '/', 0, '>', 0};
        Files.write(source, bytes);
        Path xml = temp.resolve("copy.xml");
        exporter(xml, true).save("copy.xml", FileExport.copy(source));
        assertThat(Files.readAllBytes(xml)).isEqualTo(bytes);
        assertThat(saved).containsExactly(csv, xml);
        assertThat(errors).isEmpty();
    }

    @Test
    void cancelDeclineAndPartialWriteDoNotReplaceOrLeakFiles() throws Exception {
        Path file = temp.resolve("result.csv");
        exporter(null, true).save("result.csv", () -> { throw new AssertionError(); }, FileExport.utf8("unused"));
        assertThat(temp).isEmptyDirectory();
        Files.writeString(file, "original");
        exporter(file, false).save("result.csv", () -> { throw new AssertionError(); }, FileExport.utf8("unused"));
        exporter(file, true).save("result.csv", () -> false, out -> { throw new AssertionError(); });
        assertThat(saved).isEmpty();
        assertThat(errors).isEmpty();
        assertThat(Files.readString(file)).isEqualTo("original");
        exporter(file, true).save("result.csv", out -> {
            out.write(42);
            throw new IOException("disk full");
        });
        assertThat(errors).singleElement().asString().contains("disk full");
        assertThat(saved).isEmpty();
        assertThat(Files.readString(file)).isEqualTo("original");
        try (var files = Files.list(temp)) {
            assertThat(files.toList()).containsExactly(file);
        }
        exporter(file, true).save("result.csv", FileExport.utf8("replacement"));
        assertThat(Files.readString(file)).isEqualTo("replacement");
    }

    @Test
    void yamlRoundTripsUnicodeWithScenarioParser() throws Exception {
        Path file = temp.resolve("weather.yaml");
        String yaml = "Scenario:\n  Weather:\n    comment: K\u00fchl 3\u00b0\n    Rain:\n    Snow:\n";
        exporter(file, true).save("weather.yaml", FileExport.utf8(yaml));
        assertThat(Files.readString(file)).isEqualTo(yaml);
        var parsed = new ScenarioParser().parse(file.toString());
        assertThat(parsed.getParameters()).hasSize(1);
        assertThat(parsed.getParameters().get(0).getOptions()).containsExactly("Rain", "Snow");
    }

    @Test
    void allVisibleMenuItemsAreWiredAndInOrder() {
        var messages = new ArrayList<String>();
        var controller = new MenuController(null, (message, type) -> messages.add(message));
        var original = MenuBar.fileMenuItems;
        try {
            MenuBar.fileMenuItems = new ArrayList<>();
            JMenuBar bar = new MenuBar(null).show();
            assertThat(bar.getMenuCount()).isEqualTo(9);
            assertMenu(bar.getMenu(0), "File", "Save", "Save As", "Save as PNG", "|", "Exit");
            assertMenu(bar.getMenu(1), "Operational Scenarios", "Operational Scenario Editor");
            assertMenu(bar.getMenu(2), "Domain Modelling", "New Project", "Open", "Import Template", "Save as Template");
            assertMenu(bar.getMenu(3), "Scenario Modelling", "Save Scenario");
            assertMenu(bar.getMenu(4), "Behavior Modelling", "Sync Behaviour");
            assertMenu(bar.getMenu(5), "Operation Design Domain", "Generate OD", "ODD Manager");
            assertMenu(bar.getMenu(6), "Scenario Manager", "Scenarios List");
            assertMenu(bar.getMenu(7), "Tools", "Run Python Plugin...");
            assertMenu(bar.getMenu(8), "Help", "User Manual", "About");
            assertThat(bar.getMenu(0).getItem(0).getAccelerator()).isEqualTo(KeyStroke.getKeyStroke("control S"));
            for (int i = 0; i < bar.getMenuCount(); i++) {
                JMenu menu = bar.getMenu(i);
                for (int j = 0; j < menu.getItemCount(); j++) {
                    var item = menu.getItem(j);
                    if (item == null) continue;
                    String command = item.getActionCommand();
                    assertThat(item.getAccelerator()).isNotEqualTo(KeyStroke.getKeyStroke("control C"));
                    assertThat(item.getActionListeners()).as(command).isNotEmpty();
                    assertThat(controller.actionFor(command)).as(command).isNotNull();
                }
            }
            assertThat(MenuBar.fileMenuItems).extracting(item -> item.getText())
                    .containsExactly("New Project", "Open", "Import Template", "Save as Template",
                            "Save Scenario", "Scenarios List");
            controller.executeMenuAction("Unknown");
            assertThat(messages).containsExactly("Unknown is not available yet.");
        } finally {
            MenuBar.fileMenuItems = original;
        }
    }

    private static void assertMenu(JMenu menu, String title, String... expected) {
        assertThat(menu.getText().trim()).isEqualTo(title);
        var entries = new ArrayList<String>();
        for (int i = 0; i < menu.getItemCount(); i++) {
            var item = menu.getItem(i);
            entries.add(item == null ? "|" : item.getText());
        }
        assertThat(entries).as(title).containsExactly(expected);
    }

    @Test
    void restoredCommandsKeepOriginalPositionsAndShortcuts() {
        var original = MenuBar.fileMenuItems;
        try {
            MenuBar.fileMenuItems = new ArrayList<>();
            HiddenFunction.IMPORT_FROM_CAMEO.showForTest(() -> {
                JMenu domain = new MenuBar(null).show().getMenu(2);
                assertMenu(domain, "Domain Modelling", "New Project", "Open", "Import Template",
                        "Save as Template", "Import From Cameo");
                assertThat(domain.getItem(4).getAccelerator()).isEqualTo(KeyStroke.getKeyStroke("control C"));
            });
            HiddenFunction.GENERATE_SCENARIO_CSV.showForTest(() -> {
                JMenu scenarios = new MenuBar(null).show().getMenu(3);
                assertMenu(scenarios, "Scenario Modelling", "Generate Scenario", "Save Scenario");
                assertMenu((JMenu) scenarios.getItem(0), "Generate Scenario", "From CSV");
            });
        } finally {
            MenuBar.fileMenuItems = original;
        }
    }
}
