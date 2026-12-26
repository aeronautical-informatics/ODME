package xml.schema;

import org.apache.xerces.jaxp.validation.XMLSchema11Factory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.AttributesImpl;
import org.xml.sax.helpers.DefaultHandler;
import org.xml.sax.helpers.XMLFilterImpl;

import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/** Shared, immutable XSD 1.1 grammars. Each document gets a fresh parser and validation handler. */
public final class SesValidator {
    private static final EnumMap<SesSchema, Schema> SCHEMAS = new EnumMap<>(SesSchema.class);

    private SesValidator() {}

    public record Problem(int line, int column, String message) {
        public Problem {
            message = message.replaceAll("\\R+", " ").strip();
        }
    }

    private static synchronized Schema schema(SesSchema mode) throws SAXException {
        var compiled = SCHEMAS.get(mode);
        if (compiled == null) {
            var factory = new XMLSchema11Factory();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setResourceResolver(SesValidator::rejectResource);
            compiled = factory.newSchema(new StreamSource(new StringReader(mode.text())));
            SCHEMAS.put(mode, compiled);
        }
        return compiled;
    }

    private static org.w3c.dom.ls.LSInput rejectResource(String type, String namespace, String publicId,
                                                        String systemId, String base) {
        throw new SecurityException("External XML resources are disabled.");
    }

    public static List<Problem> validate(Path file, SesSchema mode) {
        var problems = new ArrayList<Problem>();
        try (var input = Files.newInputStream(file)) {
            var handler = schema(mode).newValidatorHandler();
            handler.setResourceResolver(SesValidator::rejectResource);
            handler.setErrorHandler(new DefaultHandler() {
                @Override public void error(SAXParseException ex) { problems.add(problem(ex)); }
                @Override public void fatalError(SAXParseException ex) throws SAXException { throw ex; }
            });

            var factory = SAXParserFactory.newDefaultInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            var reader = factory.newSAXParser().getXMLReader();
            reader.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            var filter = new XMLFilterImpl(reader) {
                @Override public InputSource resolveEntity(String publicId, String systemId) throws SAXException {
                    throw new SAXException("External XML entities are disabled.");
                }

                @Override public void fatalError(SAXParseException ex) throws SAXException { throw ex; }

                @Override public void startElement(String uri, String local, String name, Attributes attributes)
                        throws SAXException {
                    // Hints cannot override the selected schema, including on nested elements.
                    String xsi = XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI;
                    if (attributes.getIndex(xsi, "noNamespaceSchemaLocation") < 0
                            && attributes.getIndex(xsi, "schemaLocation") < 0) {
                        super.startElement(uri, local, name, attributes);
                        return;
                    }
                    var clean = new AttributesImpl(attributes);
                    for (String hint : List.of("noNamespaceSchemaLocation", "schemaLocation")) {
                        int index = clean.getIndex(xsi, hint);
                        if (index >= 0) clean.removeAttribute(index);
                    }
                    super.startElement(uri, local, name, clean);
                }
            };
            filter.setContentHandler(handler);
            filter.parse(new InputSource(input));
            return List.copyOf(problems);
        } catch (SAXParseException ex) {
            // A malformed document can also have earlier, misleading schema diagnostics.
            return List.of(problem(ex));
        } catch (Exception ex) {
            String reason = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            return List.of(new Problem(0, 0, "Cannot validate " + file.getFileName() + ". " + reason));
        }
    }

    private static Problem problem(SAXParseException ex) {
        return new Problem(ex.getLineNumber(), ex.getColumnNumber(), ex.getMessage());
    }

    public static String message(SesSchema mode, List<Problem> problems) {
        if (problems.isEmpty()) {
            String subject = mode == SesSchema.MODEL ? "model" : "scenario";
            return "Valid. The " + subject + " matches the ODME schema.";
        }
        var result = new StringBuilder().append(problems.size()).append(problems.size() == 1 ? " problem" : " problems");
        for (var problem : problems) {
            result.append('\n');
            if (problem.line() > 0) {
                result.append("Line ").append(problem.line()).append(", column ").append(problem.column()).append(" — ");
            }
            result.append(problem.message());
        }
        return result.toString();
    }
}
