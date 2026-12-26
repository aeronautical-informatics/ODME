package odme.odmeeditor;

import behaviourtreetograph.BehaviourXmlWorkflow;
import odme.core.FileConvertion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BehaviorTreeLinksTest {
    @TempDir Path project;
    private static final String TREE = "OutputBehaviourxml.xml";
    private static final String MERGED = "MergedXMLforxsd.xml";
    private static final String INPUT = "xmlforxsd.xml";
    private static final String ENTITY = """
            <entity name="Scenario"><aspect name="Approach"><entity name="Plane">
              <var name="speed" default="120"/>
            </entity></aspect></entity>
            """;

    private OperationalScenarios model() throws Exception {
        var data = OperationalScenarios.load(project);
        data.add().put("name", "Cloud").put("description", "Cloud break-out").put("behaviorTree", "B2");
        data.add().put("name", "Rain").put("description", "Low visibility");
        data.addRequirement().put("text", "The function shall report <visibility> & height.");
        data.addRequirement().put("text", "The function shall report rain.");
        data.setLinked(0, "OS-1", true);
        data.setLinked(0, "OS-2", true);
        data.setLinked(0, "OS-9", true);
        data.setLinked(1, "OS-2", true);
        data.save(false);
        return data;
    }

    private Path dynamic(String name, String tree, String dataset) throws Exception {
        var folder = Files.createDirectory(project.resolve(name));
        Files.writeString(folder.resolve(INPUT), ENTITY);
        Files.writeString(folder.resolve(TREE), """
                <root main_tree_to_execute="%s"><BehaviourTree ID="%s"><Action name="See"/></BehaviourTree></root>
                """.formatted(tree, tree));
        var catalog = ScenarioCatalog.load(project);
        catalog.append(name, "", "", null);
        catalog.scenarios().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow().assign(dataset);
        catalog.save();
        return folder;
    }

    private Element root(Path file) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file.toFile()).getDocumentElement();
    }

    private Element first(Element root, String tag) {
        return (Element) root.getElementsByTagName(tag).item(0);
    }

    private void merge(Path folder) throws Exception {
        BehaviourXmlWorkflow.mergeIntoScenario(folder.resolve(INPUT), folder.resolve(TREE), folder.resolve(MERGED));
    }

    @Test
    void optionalTreeSurvivesReloadButNotDuplication() throws Exception {
        model();
        var data = OperationalScenarios.load(project);
        assertThat(data.treeOwner("B2")).isZero();
        assertThat(data.get(1).has("behaviorTree")).isFalse();
        assertThat(data.duplicate(0).has("behaviorTree")).isFalse();
        data.get(0).put("behaviorTree", " ");
        data.save(false);
        var old = OperationalScenarios.load(project);
        assertThat(old.get(0).has("behaviorTree")).isFalse();
        assertThat(old.treeOwner("B2")).isEqualTo(-1);
        assertThat(old.scenarioIds(0)).containsExactly("OS-1", "OS-2", "OS-9");
    }

    @Test
    void duplicateTreeNamesIdentifyTheFileAndTree() throws Exception {
        var data = model();
        data.get(1).put("behaviorTree", "B2");
        assertThatThrownBy(() -> data.save(false)).hasMessageContaining("B2").hasMessageContaining(OperationalScenarios.FILE);
        var file = project.resolve(OperationalScenarios.FILE);
        Files.writeString(file, """
                {"operationalScenarios":[{"id":"OS-1","behaviorTree":"B2"},{"id":"OS-2","behaviorTree":"B2"}]}
                """);
        assertThatThrownBy(() -> OperationalScenarios.load(project)).isInstanceOf(IOException.class)
                .hasMessageContaining("B2").hasMessageContaining(OperationalScenarios.FILE);
    }

    @Test
    void listsSortedTreesAndCountsByDatasetDespiteUnreadableOrStaticScenarios() throws Exception {
        dynamic("Test1", "B2", "Test-B");
        dynamic("Ref", "B2", "Reference");
        dynamic("Test2", "B1", "Test-B");
        Files.delete(dynamic("Static", "B3", "").resolve(TREE));
        Files.writeString(dynamic("Damaged", "B4", "").resolve(TREE), "<root>");
        var scan = DynamicScenarios.scan(project);
        assertThat(scan.names()).containsExactly("B1", "B2");
        assertThat(scan.summary("B2")).contains("2 dynamic scenarios", "1 Test-B", "1 Reference");
        assertThat(scan.summary("B1")).contains("1 dynamic scenario", "1 Test-B");
        assertThat(scan.plan(model()).unmerged()).isEqualTo(3);
    }

    @Test
    void selectorBlocksTakenTreesAndKeepsMissingNamesUntilCleared() throws Exception {
        var data = model();
        dynamic("Test", "B2", "");
        data.get(1).put("behaviorTree", "Lost");
        var scan = DynamicScenarios.scan(project);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            var selector = new BehaviorTreeSelector(data, scan, () -> {});
            selector.bind(1);
            var box = (javax.swing.JComboBox<?>) selector.getComponent(0);
            assertThat(box.getSelectedItem().toString()).isEqualTo("Lost (not found)");
            assertThat(box.getItemAt(1).toString()).isEqualTo("B2 (OS-1)");
            box.setSelectedIndex(1);
            assertThat(data.get(1).path("behaviorTree").asText()).isEqualTo("Lost");
            box.setSelectedIndex(0);
            assertThat(data.get(1).has("behaviorTree")).isFalse();
            assertThat(data.treeOwner("B2")).isZero();
        });
    }

    @Test
    void saveKeepsTreeNameOrDefaultsToMainTree() throws Exception {
        var folder = dynamic("Test", "B2", "");
        var graph = Files.writeString(folder.resolve("graph.xml"), "<start><Events><Detect/></Events></start>");
        for (String expected : List.of("B2", "MainTree")) {
            var output = folder.resolve(TREE);
            if ("MainTree".equals(expected)) Files.delete(output);
            BehaviourXmlWorkflow.exportBehaviourTree(graph, output);
            assertThat(root(output).getAttribute("main_tree_to_execute")).isEqualTo(expected);
            assertThat(first(root(output), "BehaviourTree").getAttribute("ID")).isEqualTo(expected);
        }
    }

    @Test
    void renamingLinkedTreeWarnsOnlyAboutOtherUsersBeforeChangingAnything() throws Exception {
        var data = model();
        var folder = dynamic("Current", "B2", "Test-B");
        for (int i = 0; i < 8; i++) dynamic("Other" + i, "B2", i == 7 ? "Reference" : "Test-B");
        dynamic("Unrelated", "B3", "");
        var original = Files.readAllBytes(project.resolve(OperationalScenarios.FILE));

        assertThat(data.mergeQuestion(folder, "B2_Variant", 0)).contains(
                "OS-1 — Cloud is linked to B2. Replace it with B2_Variant?\n"
                        + "8 other dynamic scenarios with B2 will lose their link.");
        assertThat(data.treeOwner("B2")).isZero();
        assertThat(data.treeOwner("B2_Variant")).isEqualTo(-1);
        assertThat(Files.readAllBytes(project.resolve(OperationalScenarios.FILE))).isEqualTo(original);
        assertThat(BehaviourXmlWorkflow.readTreeName(folder.resolve(TREE))).isEqualTo("B2");
        assertThat(folder.resolve(MERGED)).doesNotExist();
    }

    @Test
    void moveAndReplacementShareOneQuestionAndCountAllUsersOfTheDisplacedTree() throws Exception {
        var data = model();
        data.get(1).put("behaviorTree", "B3");
        data.save(false);
        var folder = dynamic("Current", "B2", "Test-B");
        dynamic("Rain", "B3", "Reference");

        assertThat(data.mergeQuestion(folder, "B2", 1)).contains(
                "OS-2 — Rain is linked to B3. Move B2 from OS-1 — Cloud to OS-2 — Rain and replace B3?\n"
                        + "1 other dynamic scenario with B3 will lose its link.");
        assertThat(data.treeOwner("B2")).isZero();
        assertThat(data.treeOwner("B3")).isOne();
        BehaviourXmlWorkflow.mergeIntoScenario(folder.resolve(INPUT), folder.resolve(TREE), folder.resolve(MERGED),
                data, "B2", 1);
        var saved = OperationalScenarios.load(project);
        assertThat(saved.treeOwner("B2")).isOne();
        assertThat(saved.treeOwner("B3")).isEqualTo(-1);
    }

    @Test
    void unchangedLinksAndNewAssignmentsNeedNoConfirmation() throws Exception {
        var data = model();
        var folder = dynamic("Current", "B2", "Test-B");
        assertThat(data.mergeQuestion(folder, "B2", 0)).isEmpty();
        assertThat(data.mergeQuestion(folder, "Unused", 1)).isEmpty();
        assertThat(data.mergeQuestion(folder, "B2", 1)).contains("Move B2 from OS-1 — Cloud to OS-2 — Rain?");
    }

    @Test
    void emptySelectionMergesRenamedTreeWithoutReplacingOriginalLink() throws Exception {
        var data = model();
        var folder = dynamic("Current", "B2", "Test-B");
        assertThat(data.mergeQuestion(folder, "B2_Variant", -1)).isEmpty();
        BehaviourXmlWorkflow.mergeIntoScenario(folder.resolve(INPUT), folder.resolve(TREE), folder.resolve(MERGED),
                data, "B2_Variant", -1);
        var saved = OperationalScenarios.load(project);
        assertThat(saved.treeOwner("B2")).isZero();
        assertThat(saved.treeOwner("B2_Variant")).isEqualTo(-1);
        assertThat(BehaviourXmlWorkflow.readTreeName(folder.resolve(TREE))).isEqualTo("B2_Variant");
        assertThat(Files.readString(folder.resolve(MERGED))).doesNotContain("operationalScenario", "requirement");
    }

    @Test
    void mergeRenamesTreeAndTransfersLink() throws Exception {
        var data = model();
        var folder = dynamic("Test", "MainTree", "");
        BehaviourXmlWorkflow.mergeIntoScenario(folder.resolve(INPUT), folder.resolve(TREE), folder.resolve(MERGED),
                data, "B2", 1);
        var tree = root(folder.resolve(TREE));
        assertThat(tree.getAttribute("main_tree_to_execute")).isEqualTo("B2");
        assertThat(first(tree, "BehaviourTree").getAttribute("ID")).isEqualTo("B2");
        var merged = root(folder.resolve(MERGED));
        assertThat(first(merged, "behaviour").getAttribute("name")).isEqualTo("B2");
        assertThat(first(merged, "operationalScenario").getAttribute("id")).isEqualTo("OS-2");
        var saved = OperationalScenarios.load(project);
        assertThat(saved.get(0).has("behaviorTree")).isFalse();
        assertThat(saved.treeOwner("B2")).isOne();
    }

    @Test
    void failedMergeThrowsAndLeavesPreviousFilesIntact() throws Exception {
        var data = model();
        var folder = dynamic("Test", "MainTree", "");
        Files.writeString(folder.resolve(MERGED), "previous");
        Files.writeString(folder.resolve(INPUT), "<wrong/>");
        assertThatThrownBy(() -> BehaviourXmlWorkflow.mergeIntoScenario(folder.resolve(INPUT), folder.resolve(TREE),
                folder.resolve(MERGED), data, "B2", 1)).isInstanceOf(IOException.class);
        assertThat(data.treeOwner("B2")).isZero();
        assertThat(Files.readString(folder.resolve(MERGED))).isEqualTo("previous");
        assertThat(BehaviourXmlWorkflow.readTreeName(folder.resolve(TREE))).isEqualTo("MainTree");
        assertThat(OperationalScenarios.load(project).treeOwner("B2")).isZero();
    }

    @Test
    void mergeIncludesOnlyLocalTargetsAndOnlyForALinkedTree() throws Exception {
        model();
        var linked = dynamic("Linked", "B2", "");
        var other = dynamic("Other", "B1", "");
        merge(linked);
        merge(other);
        var root = root(linked.resolve(MERGED));
        assertThat(root.getElementsByTagName("operationalScenario").getLength()).isOne();
        assertThat(root.getElementsByTagName("requirement").getLength()).isOne();
        assertThat(first(root, "requirement").getAttribute("id")).isEqualTo("R1");
        assertThat(first(root, "requirementRef").getAttribute("id")).isEqualTo("R1");
        assertThat(root.getElementsByTagName("scenarioRef").getLength()).isOne();
        assertThat(first(root, "scenarioRef").getAttribute("id")).isEqualTo("OS-1");
        assertThat(Files.readString(other.resolve(MERGED))).doesNotContain("operationalScenario", "requirement");
    }

    @Test
    void updateChangesOnlyOperationalElementsAndIsByteStableOnRepeat() throws Exception {
        var data = model();
        var folder = dynamic("Test", "B2", "");
        merge(folder);
        var file = folder.resolve(MERGED);
        var before = root(file);
        var scan = DynamicScenarios.scan(project);
        assertThat(scan.plan(data).changes()).isEmpty();
        data.requirement(0).put("text", "Changed\nÜberprüfung ≤ 2");
        data.save(false);
        var plan = scan.plan(data);
        assertThat(plan.changes()).hasSize(1);
        assertThat(plan.apply()).isEmpty();
        var after = root(file);
        assertThat(first(after, "text").getTextContent()).isEqualTo("Changed\nÜberprüfung ≤ 2");
        for (String tag : List.of("aspect", "behaviour")) {
            assertThat(first(before, tag).isEqualNode(first(after, tag))).isTrue();
        }
        byte[] bytes = Files.readAllBytes(file);
        assertThat(scan.plan(data).changes()).isEmpty();
        assertThat(Files.readAllBytes(file)).isEqualTo(bytes);
        data.get(0).remove("behaviorTree");
        data.save(false);
        assertThat(scan.plan(data).apply()).isEmpty();
        assertThat(Files.readString(file)).doesNotContain("operationalScenario", "requirement");
        assertThat(scan.plan(data).changes()).isEmpty();
    }

    @Test
    void failedReplacementIsListedAndOtherFilesAreStillUpdated() throws Exception {
        var data = model();
        var bad = dynamic("Bad", "B2", "");
        var good = dynamic("Good", "B2", "");
        merge(bad);
        merge(good);
        var before = Files.readAllBytes(bad.resolve(MERGED));
        data.get(0).put("description", "Updated");
        data.save(false);
        var plan = DynamicScenarios.scan(project).plan(data);
        var failures = plan.apply((temp, target) -> {
            if (target.getParent().equals(bad)) throw new IOException("read-only");
            Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        });
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0)).contains("Bad", "read-only");
        assertThat(Files.readAllBytes(bad.resolve(MERGED))).isEqualTo(before);
        assertThat(first(root(good.resolve(MERGED)), "description").getTextContent()).isEqualTo("Updated");
    }

    @Test
    void generatedSchemaAllowsTreeAndTypedOperationalDataButRejectsUnknownChildren() throws Exception {
        var data = model();
        data.get(0).putArray("events").addObject().put("event", "Descend").put("expectedOutput", "Visible");
        data.get(0).putArray("startConditions").addObject().put("condition", "Cloud").put("basis", "Given");
        data.get(0).putObject("startOutsideOdd").put("intended", true);
        data.requirement(0).put("reviewedBy", "Test").put("reviewDate", "2026-12-26");
        data.save(false);
        var folder = dynamic("Test", "B2", "");
        merge(folder);
        Path file = project.resolve("ses.xsd");
        new FileConvertion().createSES(file.toString());
        String schema = Files.readString(file).replace("vc:minVersion=\"1.1\"", "").replaceAll("(?m)^.*<xs:assert.*$", "");
        var validator = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                .newSchema(new StreamSource(new StringReader(schema))).newValidator();
        String xml = Files.readString(folder.resolve(MERGED));
        validator.validate(new StreamSource(new StringReader(xml)));
        String bad = xml.replace("</operationalScenario>", "<unknown/></operationalScenario>");
        assertThatThrownBy(() -> validator.validate(new StreamSource(new StringReader(bad)))).isInstanceOf(SAXException.class);
    }

    @Test
    void standaloneExportKeepsEmptyOutsideFlagReviewAndTreeBeforeReferences() throws Exception {
        var data = model();
        data.get(0).putObject("startOutsideOdd").put("intended", true);
        data.requirement(0).put("reviewedBy", "A & B").put("reviewDate", "2026-12-26");
        var out = new ByteArrayOutputStream();
        OperationalScenarioXml.write(data, "Demo", out);
        var root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(out.toByteArray())).getDocumentElement();
        assertThat(first(root, "startOutsideOdd").getTextContent()).isEmpty();
        assertThat(first(root, "behaviorTree").getAttribute("name")).isEqualTo("B2");
        var req = first(root, "requirement");
        assertThat(req.getAttribute("reviewedBy")).isEqualTo("A & B");
        assertThat(req.getAttribute("reviewDate")).isEqualTo("2026-12-26");
        String xml = out.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(xml.indexOf("<behaviorTree")).isLessThan(xml.indexOf("<requirementRef"));
    }

    @Test
    void syntheticRunwayDistributionUpdates45FilesWith81Requirements() throws Exception {
        var data = OperationalScenarios.load(project);
        var files = new ArrayList<Path>();
        for (int i = 1; i <= 5; i++) {
            String tree = "B" + i;
            data.add().put("name", tree).put("description", "Approach").put("behaviorTree", tree);
            for (int j = 0; j < (i == 5 ? 1 : 2); j++) {
                data.addRequirement().put("text", "The function shall detect " + tree);
                data.setLinked(data.requirementCount() - 1, "OS-" + i, true);
            }
            for (int j = 0; j < 9; j++) {
                var folder = dynamic(tree + "-" + j, tree, j == 8 ? "Reference" : "Test-B");
                merge(folder);
                files.add(folder.resolve(MERGED));
            }
        }
        data.save(false);
        var scan = DynamicScenarios.scan(project);
        assertThat(scan.names()).hasSize(5);
        for (String name : scan.names()) assertThat(scan.summary(name)).contains("9 dynamic scenarios", "8 Test-B", "1 Reference");
        var plan = scan.plan(data);
        assertThat(plan.linked()).isEqualTo(45);
        assertThat(plan.changes()).hasSize(45);
        assertThat(plan.apply()).isEmpty();
        int requirements = 0;
        for (Path file : files) {
            var root = root(file);
            assertThat(root.getElementsByTagName("operationalScenario").getLength()).isOne();
            requirements += root.getElementsByTagName("requirement").getLength();
        }
        assertThat(requirements).isEqualTo(81);
        assertThat(scan.plan(data).changes()).isEmpty();
    }
}
