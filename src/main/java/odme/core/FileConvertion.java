package odme.core;

import javax.swing.tree.TreePath;
import javax.swing.JOptionPane;

import odme.jtreetograph.JtreeToGraphGeneral;
import odme.odmeeditor.ODMEEditor;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Scanner;
import java.util.function.BiConsumer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/**
 * <h1>FileConvertion</h1>
 * <p>
 * This class is used to convert files to desired formats which are used in the
 * project for various purposes.
 * </p>
 *
 * @author ---
 * @version ---
 */
public class FileConvertion {

    // for modifying the generated xml output
    public void xmlToXSDConversion() {
        convert("/outputgraphxmlforxsd.xml", "/xsdfromxml.xsd",
                this::writeSchema);
    }

    private void writeSchema(Scanner in, PrintWriter f0) {

        int entiyAfterMAsp = 0;
        while (in.hasNext()) {

            String mod = null;
            String line = in.nextLine();
            String backConstraints = line;

            if (line.startsWith("<?")) { // have to solve space problem for this line
                f0.println("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>");
                f0.println("<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" "
                           + "\n xmlns:vc=\"http://www.w3.org/2007/XMLSchema-versioning\" "
                           + "\n elementFormDefault=\"qualified\" vc:minVersion=\"1.1\" >");
                f0.println(); // for one line gap

            } 
            else if (line.startsWith("</")) {
                String result = line.replaceAll("[</>]", "");

                if (result.endsWith("Dec")) {
                    mod = "</xs:sequence>";
                    f0.println(mod);

                } 
                else if (result.endsWith("MAsp")) {

                    mod = "</xs:sequence>";
                    f0.println(mod);

                } 
                else if (result.endsWith("Spec")) {
                    mod = "</xs:choice>";
                    f0.println(mod);

                } 
                else if (result.endsWith("Seq")) {
                    mod = "</xs:sequence>";
                    f0.println(mod);
                } 
                else {
                    f0.println("<xs:attribute name=\"name\" use=\"optional\"/> ");
                    f0.println("</xs:complexType>");
                    mod = "</xs:element>";
                    f0.println(mod);
                }

            } 
            else if (line.startsWith("<")) {
                if (line.endsWith("/>")) {
                    String result = line.replaceAll("[</>]", "");

                    if (result.endsWith("Var")) {
                        String novarresult = result.replace("Var", "");

                        // variable with proper style
                        String[] properties = novarresult.split(",");
                        if (properties[1].equals("string") || properties[1].equals("boolean")) {
                            f0.println(
                                    "<xs:attribute name=\"" + properties[0] + "\" type=\"" + properties[1]
                                            + "\" default=\"" + properties[2]
                                    + "\">"); // Author: Vadece Kamdem--> I added "\" type=\"" + properties[1] + so that the type should be seen
                            f0.println("</xs:attribute>");
                        } 
                        else {
                            f0.println(
                                    "<xs:attribute name=\"" + properties[0] + "\" type=\"" + properties[1] + "\" default=\"" + properties[2]
                                    + "\">");
                            f0.println("<xs:simpleType>");
                            f0.println("<xs:restriction base=\"xs:" + properties[1] + "\">");
                            f0.println("<xs:type  value=\"" + properties[1] + "\"/>");
                            f0.println("<xs:minInclusive  value=\"" + properties[3] + "\"/>");
                            f0.println("<xs:maxInclusive value=\"" + properties[4] + "\"/>");
                            f0.println("</xs:restriction>");
                            f0.println("</xs:simpleType>");
                            f0.println("</xs:attribute>");
                        }

                    }
                    else if (result.endsWith("Behaviour")) {
                        String nobresult = result.replace("Behaviour", "");

                        // behaviour with proper style
                        String[] properties = nobresult.split(",");
                        f0.println("<xs:attribute name=\"" + properties[0] + "\">");
                        f0.println("</xs:attribute>");

                    }
                    else if (result.endsWith("Con")) {
                        String constraint = backConstraints.substring(1, backConstraints.length() - "Con/>".length());
                        f0.println("<xs:assert test=\"" + escapeXmlAttribute(constraint) + "\" />");
                    } 
                    else if (result.endsWith("RefNode")) {
                        String noRefNoderesult = result.replace("RefNode", "");

                        if (noRefNoderesult.endsWith("Dec") || noRefNoderesult.endsWith("MAsp")) {
                            f0.println("<xs:sequence ref=\"" + noRefNoderesult + "\"/>");
                        } 
                        else if (noRefNoderesult.endsWith("Spec")) {
                            f0.println("<xs:choice ref=\"" + noRefNoderesult + "\"/>");
                        } 
                        else {
                            f0.println("<xs:element ref=\"" + noRefNoderesult + "\"/>");
                        }

                    } 
                    else {
                        mod = "<xs:element name=\"" + result + "\"/>";
                        f0.println(mod);
                    }

                } 
                else {
                    String result = line.replaceAll("[</>]", "");

                    if (result.endsWith("Dec")) {
                        mod = "<xs:sequence id=\"" + result + "\">";
                        f0.println(mod);

                    } 
                    else if (result.endsWith("MAsp")) {
                        mod = "<xs:sequence id=\"" + result + "\">";
                        f0.println(mod);
                        entiyAfterMAsp = 1;

                    } 
                    else if (result.endsWith("Spec")) {
                        mod = "<xs:choice id=\"" + result + "\">";
                        f0.println(mod);
                    } 
                    else {
                        if (entiyAfterMAsp == 1) {
                            mod = "<xs:element name=\"" + result
                                  + "\" minOccurs=\"0\" maxOccurs=\"unbounded\">";
                            f0.println(mod);
                            f0.println("<xs:complexType>");

                            entiyAfterMAsp = 0;
                        } 
                        else if (result.endsWith("Seq")) {
                            mod = "<xs:sequence>";
                            f0.println(mod);
                        } 
                        else {
                            mod = "<xs:element name=\"" + result + "\">";
                            f0.println(mod);
                            f0.println("<xs:complexType>");
                        }
                    }
                }
            }
        }

        f0.println("</xs:schema>");
    }

    public void behaviourAdditionToNode(TreePath key, String variableName) { // Author: Vadece Kamdem
        convert("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdvar.xml",
                (in, out) -> writeBehaviours(in, out, key, variableName));
        copyFileToExistingOne();
    }

    private void writeBehaviours(Scanner in, PrintWriter f0, TreePath key, String variableName) {
        Object[] stringArrayRev = key.getPath();

        int len = stringArrayRev.length;
        int count = 0;
        while (in.hasNext()) {
            String line = in.nextLine();
            String backLine = line;

            if (line.startsWith("<?")) { // have to solve space problem for this line
                f0.println("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>");
            }
            else if (line.startsWith("<if(")) {
                f0.println(backLine);
            }
            else if (line.startsWith("<")) {
                String result = line.replaceAll("[</>]", "");

                if (count < len) {
                    if (result.equals(stringArrayRev[count].toString())) {
                        count++;
                    }
                    if (count == len) {
                        if (line.endsWith("/>")) {
                            f0.println("<" + result + ">");
                            f0.println(variableName + "Behaviour");
                            f0.println("</" + result + ">");
                        }
                        else if (line.startsWith("<")) {
                            f0.println("<" + result + ">");
                            f0.println(variableName + "Behaviour");
                        }
                        else {
                            f0.println(line);
                        }
                    }
                    else {
                        f0.println(line);
                    }
                }
                else {
                    f0.println(line);
                }
            }
            else {
                f0.println(line);
            }
        }
    }

    public void variableAdditionToNode(TreePath key, String variableName) {
        convert("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdvar.xml",
                (in, out) -> writeVariables(in, out, key, variableName));
        copyFileToExistingOne();
    }

    private void writeVariables(Scanner in, PrintWriter f0, TreePath key, String variableName) {
        Object[] stringArrayRev = key.getPath();

        int len = stringArrayRev.length;
        int count = 0;
        while (in.hasNext()) {
            String line = in.nextLine();
            String backLine = line;

            if (line.startsWith("<?")) { // have to solve space problem for this line
                f0.println("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>");
            } 
            else if (line.startsWith("<if(")) {
                f0.println(backLine);
            } 
            else if (line.startsWith("<")) {
                String result = line.replaceAll("[</>]", "");

                if (count < len) {
                    if (result.equals(stringArrayRev[count].toString())) {
                        count++;
                    }
                    if (count == len) {
                        if (line.endsWith("/>")) {
                            f0.println("<" + result + ">");
                            f0.println(variableName + "Var");
                            f0.println("</" + result + ">");
                        }
                        else if (line.startsWith("<")) {
                            f0.println("<" + result + ">");
                            f0.println(variableName + "Var");
                        } 
                        else {
                            f0.println(line);
                        }
                    } 
                    else {
                        f0.println(line);
                    }
                } 
                else {
                    f0.println(line);
                }
            } 
            else {
                f0.println(line);
            }
        }
    }

    public void constraintAdditionToNode(String selectedNode, String variableName) {
        Scanner in = null;
        try {
            in = new Scanner(new File(EditorContext.getInstance().getFileLocation() + "/" + "/outputgraphxmlforxsd.xml"));
//                    EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/outputgraphxmlforxsd.xml"));
        } 
        catch (FileNotFoundException e) {
            e.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        PrintWriter f0 = null;
        try {
            f0 = new PrintWriter(new FileWriter( EditorContext.getInstance().getFileLocation() + "/" + "/outputgraphxmlforxsdvar.xml"));
//                    EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() + "/outputgraphxmlforxsdvar.xml"));
        } 
        catch (IOException e1) {
            e1.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e1.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        while (in.hasNext()) { // Iterates each line in the file
            String line = in.nextLine();

            if (line.startsWith("<?")) { // have to solve space problem for this line
                f0.println("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>");
            } 
            else if (line.startsWith("</")) {
                String result = line.replaceAll("[</>]", "");

                if (result.equals(selectedNode)) {
                    f0.println(line);
                    f0.println(variableName + "Con");
                    //System.out.println(selectedNode + ": \n" + variableName);
                } 
                else {
                    f0.println(line);
                }
            } 
            else {
                f0.println(line);
            }
        }
        in.close();
        f0.close();
        copyFileToExistingOne();
    }

    private String escapeXmlAttribute(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("\n", "&#10;").replace("\r", "&#13;").replace("\t", "&#9;");
    }

    public void placeAssertInRightPosition() {
        Path directory = Path.of(EditorContext.getInstance().getWorkingDir());
        Path source = directory.resolve("xsdfromxml.xsd");
        Path staging = directory.resolve("outputgraphxmlforxsdvar.xml");
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            var document = factory.newDocumentBuilder().parse(source.toFile());
            var nodes = document.getElementsByTagNameNS(XMLConstants.W3C_XML_SCHEMA_NS_URI, "assert");
            if (nodes.getLength() == 0) {
                Files.copy(source, staging, StandardCopyOption.REPLACE_EXISTING);
                copyxsdfromxmlToRootNodeNameXSD();
                return;
            }
            // Snapshot the live NodeList before moving nodes changes document order.
            var assertions = new ArrayList<Element>();
            for (int index = 0; index < nodes.getLength(); index++) {
                assertions.add((Element) nodes.item(index));
            }
            for (Element assertion : assertions) {
                Node owner = assertion.getParentNode();
                while (owner != null && !(owner instanceof Element element
                        && XMLConstants.W3C_XML_SCHEMA_NS_URI.equals(element.getNamespaceURI())
                        && "complexType".equals(element.getLocalName()))) {
                    owner = owner.getParentNode();
                }
                if (owner == null) {
                    throw new IllegalStateException("Schema assertion has no owning xs:complexType.");
                }
                owner.appendChild(assertion);
            }
            var transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            removeBlankTextNodes(document);
            transformer.transform(new DOMSource(document), new StreamResult(staging.toFile()));
        } catch (ParserConfigurationException | SAXException | IOException | TransformerException error) {
            throw new IllegalStateException("Unable to relocate schema assertions: " + error.getMessage(), error);
        }
        copyChangedXSDtoOldOne();
        copyxsdfromxmlToRootNodeNameXSD();
    }

    private void removeBlankTextNodes(Node parent) {
        for (Node child = parent.getFirstChild(); child != null;) {
            Node next = child.getNextSibling();
            if (child.getNodeType() == Node.TEXT_NODE && child.getTextContent().isBlank()) {
                parent.removeChild(child);
            } else {
                removeBlankTextNodes(child);
            }
            child = next;
        }
    }

    public void constraintAdditionToNode(TreePath key, String variableName) {
        convert("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdvar.xml",
                (in, out) -> writeConstraints(in, out, key, variableName));
        copyFileToExistingOne();
    }

    private void writeConstraints(Scanner in, PrintWriter f0, TreePath key, String variableName) {
        Object[] stringArrayRev = key.getPath();

        int len = stringArrayRev.length;
        int count = 0;
        while (in.hasNext()) { // Iterates each line in the file
            String line = in.nextLine();
            if (line.startsWith("<?")) { // have to solve space problem for this line
                f0.println("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>");
            } 
            else if (line.startsWith("<")) {
                String result = line.replaceAll("[</>]", "");

                if (count < len) {
                    if (result.equals(stringArrayRev[count].toString())) {
                        count++;
                    }
                    if (count == len) {
                        if (line.endsWith("/>")) {
                            f0.println(line);
                            f0.println(variableName + "Con");
                        } 
                        else if (!line.startsWith("</")) {
                            f0.println(line);
                            f0.println(variableName + "Con");
                        }
                        else {
                            f0.println(line);
                        }

                    } 
                    else {
                        f0.println(line);
                    }
                } 
                else {
                    f0.println(line);
                }
            } 
            else {
                f0.println(line);
            }
        }
    }

    public void addingUniformityRefNodeToXML(String[] stringArrayRev, String cellName) {
        convert("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdvar.xml",
                (in, out) -> writeReference(in, out, stringArrayRev, cellName));
        copyFileToExistingOne();
    }

    private void writeReference(Scanner in, PrintWriter f0, String[] stringArrayRev, String cellName) {
        int len = stringArrayRev.length;
        int count = 0;
        while (in.hasNext()) { // Iterates each line in the file
            String line = in.nextLine();
            String backline = line; // for assert statement

            if (line.startsWith("<?")) { // have to solve space problem for this line
                f0.println("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>");
            } 
            else if (line.startsWith("if")) {
                f0.println(backline);
            } 
            else if (line.startsWith("</")) {
                f0.println(line);
            } 
            else if (line.startsWith("<")) {
                String result = line.replaceAll("[</>]", "");

                if (count < len) {
                    if (result.equals(stringArrayRev[count])) {
                        count++;
                    }
                    if (count == len) {
                        f0.println(line);
                        f0.println("<" + cellName + "RefNode/>");
                    } 
                    else {
                        f0.println(line);
                    }
                } else {
                    f0.println(line);
                }
            } 
            else {
                f0.println(line);
            }
        }
    }

    // this file is used when in one node there will be multiple aspect or
    // combination of aspect and specialization or multiaspect. It add Seq node and
    // for this i get <entity name="Seq">
    // to remove <entity name="Seq"> i have added Seq ignore in xmlOutputForXSD
    // conversion function in JtreToGraph class
    //
    public void fixingSequenceProblem(String[] stringArrayRev) {
        convert("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdseq.xml",
                (in, out) -> writeSequence(in, out, stringArrayRev));
        copyfixingSequenceFileToExistingOne();
    }

    private void writeSequence(Scanner in, PrintWriter f0, String[] stringArrayRev) {
        int len = stringArrayRev.length;
        int count = 0;
        String seqNode = "";

        while (in.hasNext()) { // Iterates each line in the file
            String line = in.nextLine();
            String backline = line;

            if (line.startsWith("<?")) { // have to solve space problem for this line
                f0.println("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>");
            } 
            else if (line.startsWith("if")) {
                f0.println(backline);

            } 
            else if (line.startsWith("</")) {

                String result = line.replaceAll("[</>]", "");
                if (result.equals(seqNode)) {
                    f0.println("</Seq>");
                    f0.println(line);
                } 
                else {
                    f0.println(line);
                }

            } 
            else if (line.startsWith("<")) {
                String result = line.replaceAll("[</>]", "");

                if (count < len) {
                    if (result.equals(stringArrayRev[count])) {
                        count++;
                    }
                    if (count == len) {
                        f0.println(line);
                        seqNode = result;
                        f0.println("<Seq>");
                    } 
                    else {
                        f0.println(line);
                    }
                } 
                else {
                    f0.println(line);
                }
            } 
            else {
                f0.println(line);
            }
        }
    }

    public void modifyXmlOutputForRefNode() {
    	copyModifyHelper("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdvar.xml", "/>");
    }

    /**
     * Modify the generated graphxml.xml output from graph to remove <start> and
     * </start> tag from the file.
     */
    public void modifyXmlOutputForXSD() {
    	copyModifyHelper("/outputgraphxmlforxsd.xml", "/graphxmluniformity.xml", "start>");
    }

    public void copyChangedXSDtoOldOne() {
    	copyModifyHelper("/xsdfromxml.xsd", "/outputgraphxmlforxsdvar.xml", null);
    }
    
    public void copyFileToExistingOne() {
    	copyModifyHelper("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdvar.xml", null);
    }
    
    public void copyfixingSequenceFileToExistingOne() {
    	copyModifyHelper("/outputgraphxmlforxsd.xml", "/outputgraphxmlforxsdseq.xml", null);
    }

    public void copyxsdfromxmlToRootNodeNameXSD() {
        String rootNodeName = JtreeToGraphGeneral.rootNodeName();
        copyModifyHelper("/" + rootNodeName + ".xsd", "/outputgraphxmlforxsdvar.xml", null);
    }
    
    private void copyModifyHelper(String target, String source, String modify) {
        convert(source, target, (in, out) -> {
            while (in.hasNext()) {
                String line = in.nextLine();
                if (modify == null || !line.endsWith(modify)) {
                    out.println(line);
                }
            }
        });
    }

    // Scanner and PrintWriter both retain I/O errors instead of throwing them.
    private void convert(String source, String target, BiConsumer<Scanner, PrintWriter> conversion) {
        String directory = EditorContext.getInstance().getWorkingDir();
        try (Scanner in = new Scanner(new File(directory + source))) {
            var out = new PrintWriter(new FileWriter(directory + target));
            try (out) {
                conversion.accept(in, out);
            }
            if (in.ioException() != null) throw in.ioException();
            if (out.checkError()) throw new IOException("Incomplete write to " + directory + target);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot create " + directory + target + ": " + ex.getMessage(), ex);
        }
    }

    public void createSES(String path) {
        PrintWriter f0 = null;
        try {
            f0 = new PrintWriter(new FileWriter(path));
        } 
        catch (IOException e1) {
            e1.printStackTrace();
            JOptionPane.showMessageDialog(null, "An error occurred: " + e1.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        // writing to the file
        String ses = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n"
                     + "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" elementFormDefault=\"qualified\"\r\n"
                     + "    xmlns:vc=\"http://www.w3.org/2007/XMLSchema-versioning\" vc:minVersion=\"1.1\">\r\n"
                     + "    \r\n" + "        <xs:complexType name=\"aspectType\">\r\n"
                     + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "    </xs:complexType>\r\n" + "\r\n"
                     + "    <xs:complexType name=\"multiAspectType\">\r\n" + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "        <xs:attribute name=\"constraint\" use=\"optional\"/>\r\n"
                     + "    </xs:complexType>\r\n" + "\r\n"
                     + "    <xs:complexType name=\"specializationType\">\r\n" + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "    </xs:complexType>\r\n" + "\r\n" + "\r\n"
                     + "    <xs:complexType name=\"varType\"> \r\n" + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "        <xs:attribute name=\"type\" use=\"optional\"/>\r\n"
                     + "        <xs:attribute name=\"default\" use=\"optional\"/>\r\n"
                     + "        <xs:attribute name=\"lower\" use=\"optional\"/>\r\n"
                     + "        <xs:attribute name=\"upper\" use=\"optional\"/>\r\n" + "        \r\n"
                     + "    </xs:complexType>\r\n" + "\r\n" + "\r\n"
                     + """
            <xs:complexType name="operationalRef">
                <xs:attribute name="id" type="xs:string" use="required"/>
            </xs:complexType>
            <xs:attributeGroup name="operationalReview">
                <xs:attribute name="status" type="xs:string"/>
                <xs:attribute name="reviewedBy" type="xs:string"/>
                <xs:attribute name="reviewDate" type="xs:date"/>
            </xs:attributeGroup>
            <xs:complexType name="operationalScenarioType">
                <xs:sequence>
                    <xs:element name="name" type="xs:string"/>
                    <xs:element name="description" type="xs:string"/>
                    <xs:element name="purpose" type="xs:string" minOccurs="0"/>
                    <xs:element name="startConditions" minOccurs="0">
                        <xs:complexType>
                            <xs:sequence>
                                <xs:element name="condition" maxOccurs="unbounded">
                                    <xs:complexType>
                                        <xs:attribute name="name" type="xs:string"/>
                                        <xs:attribute name="value" type="xs:string"/>
                                        <xs:attribute name="parameter" type="xs:string"/>
                                        <xs:attribute name="basis" type="xs:string"/>
                                    </xs:complexType>
                                </xs:element>
                            </xs:sequence>
                        </xs:complexType>
                    </xs:element>
                    <xs:element name="startOutsideOdd" type="xs:string" minOccurs="0"/>
                    <xs:element name="events" minOccurs="0">
                        <xs:complexType>
                            <xs:sequence>
                                <xs:element name="event" maxOccurs="unbounded">
                                    <xs:complexType>
                                        <xs:sequence>
                                            <xs:element name="trigger" type="xs:string" minOccurs="0"/>
                                            <xs:element name="action" type="xs:string" minOccurs="0"/>
                                            <xs:element name="expectedOutput" type="xs:string" minOccurs="0"/>
                                        </xs:sequence>
                                        <xs:attribute name="number" type="xs:positiveInteger" use="required"/>
                                    </xs:complexType>
                                </xs:element>
                            </xs:sequence>
                        </xs:complexType>
                    </xs:element>
                    <xs:element name="behaviorTree" minOccurs="0">
                        <xs:complexType>
                            <xs:attribute name="name" type="xs:string" use="required"/>
                        </xs:complexType>
                    </xs:element>
                    <xs:element name="requirementRef" type="operationalRef" minOccurs="0" maxOccurs="unbounded"/>
                </xs:sequence>
                <xs:attribute name="id" type="xs:string" use="required"/>
                <xs:attribute name="category" type="xs:string"/>
                <xs:attribute name="risk" type="xs:string"/>
                <xs:attributeGroup ref="operationalReview"/>
            </xs:complexType>
            <xs:complexType name="requirementType">
                <xs:sequence>
                    <xs:element name="name" type="xs:string" minOccurs="0"/>
                    <xs:element name="text" type="xs:string"/>
                    <xs:element name="criterion" type="xs:string" minOccurs="0"/>
                    <xs:element name="rationale" type="xs:string" minOccurs="0"/>
                    <xs:element name="scenarioRef" type="operationalRef" minOccurs="0" maxOccurs="unbounded"/>
                </xs:sequence>
                <xs:attribute name="id" type="xs:string" use="required"/>
                <xs:attribute name="type" type="xs:string"/>
                <xs:attribute name="verification" type="xs:string"/>
                <xs:attributeGroup ref="operationalReview"/>
            </xs:complexType>
            <xs:complexType name="behaviourType">
                <xs:sequence>
                    <xs:element name="root" minOccurs="0">
                        <xs:complexType mixed="true">
                            <xs:sequence>
                                <xs:any processContents="skip" minOccurs="0" maxOccurs="unbounded"/>
                            </xs:sequence>
                            <xs:anyAttribute processContents="skip"/>
                        </xs:complexType>
                    </xs:element>
                </xs:sequence>
                <xs:attribute name="name" use="required"/>
            </xs:complexType>
            """
                     + "    <xs:element name=\"entity\">\r\n"
                     + "        <xs:complexType>\r\n" + "            <xs:sequence>\r\n"
                     + "                <xs:choice minOccurs=\"0\" maxOccurs=\"unbounded\">\r\n"
                     + "                    <xs:element ref=\"aspect\"/>\r\n"
                     + "                    <xs:element ref=\"specialization\"/>\r\n"
                     + "                    <xs:element ref=\"multiAspect\"/>\r\n"
                     + "                    <xs:element ref=\"var\"/>\r\n"
                     + "                    <xs:element ref=\"behaviour\"/>\r\n" + "                    \r\n"
                     + "                </xs:choice>            \r\n" + "                \r\n"
                     + "                <xs:element name=\"operationalScenario\" type=\"operationalScenarioType\" minOccurs=\"0\"/>\r\n"
                     + "                <xs:element name=\"requirement\" type=\"requirementType\" minOccurs=\"0\" maxOccurs=\"unbounded\"/>\r\n"
                     + "            </xs:sequence>\r\n" + "\r\n"
                     + "            <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "            <xs:attribute name=\"ref\" use=\"optional\"/>\r\n" + "          \r\n"
                     + "            <xs:assert test=\"every $x in .//entity satisfies empty($x//*[@name = $x/@name])\"/> \r\n"
                     + "            <xs:assert test=\"every $x in .//entity satisfies count(*[$x/@name = $x/following-sibling::*/@name]) = 0\"/>                \r\n"
                     + "            <xs:assert test=\"every $x in .//var satisfies count(*[@name = following-sibling::*/@name]) = 0\"/>                                     \r\n"
                     + "            \r\n" + "        </xs:complexType>      \r\n" + "        \r\n"
                     + "      \r\n" + "    </xs:element>\r\n" + "\r\n"
                     + "    <xs:element name=\"aspect\" type=\"aspectType\"/>\r\n"
                     + "    <xs:element name=\"multiAspect\" type=\"multiAspectType\"/>\r\n"
                     + "    <xs:element name=\"specialization\" type=\"specializationType\"/>\r\n"
                     + "    <xs:element name=\"var\" type=\"varType\"/>\r\n"
                     + "    <xs:element name=\"behaviour\" type=\"behaviourType\"/>   \r\n" + "\r\n" + "     \r\n"
                     + "</xs:schema>\r\n" + "";

        f0.println(ses);
        f0.close();
    }
}
