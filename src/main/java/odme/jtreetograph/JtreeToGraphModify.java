package odme.jtreetograph;

import odme.core.EditorContext;
import odme.domain.transform.XmlTransformRules;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;

public class JtreeToGraphModify {
    private static final XmlTransformRules transformRules = new XmlTransformRules();

    public static void modifyXmlOutput() {
        transform("graphxml.xml", EditorContext.getInstance().getProjName() + ".xml",
                StandardCharsets.UTF_8, transformRules::applyModifyXmlOutputRules);
    }

    public static void modifyXmlOutputSES() {
        transform("projectTree.xml", EditorContext.getInstance().getProjName() + "Project.xml",
                StandardCharsets.UTF_8, transformRules::applyModifyXmlOutputRules);
    }

    public static void modifyXmlOutputFixForSameNameNode() {
        transform("outputgraphxmlforxsd.xml", "outputgraphxmlforxsdvar.xml",
                Charset.defaultCharset(), transformRules::applyModifyXmlOutputFixForSameNameNode);
        transform("outputgraphxmlforxsdvar.xml", "outputgraphxmlforxsd.xml",
                Charset.defaultCharset(), Function.identity());
    }

    static void transform(String source, String target, Charset encoding, Function<List<String>, List<String>> rules) {
        Path directory = Path.of(EditorContext.getInstance().getWorkingDir());
        List<String> lines;
        try {
            lines = Files.readAllLines(directory.resolve(source), encoding);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read " + source + ": " + ex.getMessage(), ex);
        }
        JtreeToGraphSave.writeProjectFile(directory.resolve(target), out -> {
            try (var writer = new BufferedWriter(new OutputStreamWriter(out, encoding))) {
                for (String line : rules.apply(lines)) {
                    writer.write(line);
                    writer.newLine();
                }
            }
        });
    }
}
