package odme.jtreetograph;

import odme.core.EditorContext;
import static odme.jtreetograph.JtreeToGraphVariables.*;
import static odme.behaviour.BehaviourToTree.selectedScenario;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactoryConfigurationError;

import behaviourtreetograph.JTreeToGraphBehaviour;
import org.w3c.dom.DOMException;
import org.w3c.dom.DOMImplementation;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.mxgraph.io.mxCodec;
import com.mxgraph.model.mxCell;
import com.mxgraph.util.mxXmlUtils;

import odme.odmeeditor.ODMEEditor;

public class JtreeToGraphSave {

	public static boolean saveToXMLFile(Document doc, String filePath) 
			throws TransformerException {
        if (doc != null) {
            try {
                transform(doc, new javax.xml.transform.stream.StreamResult(new File(filePath)));
                return true;
            } 
            catch (TransformerFactoryConfigurationError ex) {
                return false;
            }
        } 
        else {
            return false;
        }
    }

    static void transform(Document doc, javax.xml.transform.stream.StreamResult target) throws TransformerException {
        var transformer = javax.xml.transform.TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "0");
        transformer.transform(new javax.xml.transform.dom.DOMSource(doc), target);
    }

    public static void saveBehaviourGraph() {
        try {
            // saving into xml
            mxCodec codec = new mxCodec();
            String xml = mxXmlUtils.getXml(codec.encode(JTreeToGraphBehaviour.benhaviourGraph.getModel()));

            File ssdBehaviourGraph = new File (String.format("%s/%s/%s/%sbehaviourGraph.xml",
                    EditorContext.getInstance().getFileLocation(), EditorContext.getInstance().getProjName(),  selectedScenario, EditorContext.getInstance().getNewFileName()));
            java.io.FileWriter fw = new java.io.FileWriter(ssdBehaviourGraph);
            fw.write(xml);
            fw.close();
        }
        catch (Exception e) {
            System.out.println("Error:" + e);
        }
    }
    @FunctionalInterface
    public interface FileWrite {
        void write(OutputStream out) throws IOException, TransformerException, ParserConfigurationException;
    }

    /** Give failures (including flush and close) a filename and let the caller report them once. */
    public static void writeProjectFile(Path path, FileWrite writer) {
        try {
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                writer.write(out);
            }
        } catch (IOException | TransformerException | ParserConfigurationException | RuntimeException ex) {
            String reason = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            throw new IllegalStateException("Could not save " + path + ": " + reason, ex);
        }
    }

    public static void saveGraph() {
        var context = EditorContext.getInstance();
        Path file = Path.of(context.getWorkingDir(), context.getProjName() + "Graph.xml");
        writeProjectFile(file, out -> {
            String xml = mxXmlUtils.getXml(new mxCodec().encode(graph.getModel()));
            if (xml == null || xml.isBlank()) {
                throw new IOException("Could not encode the graph");
            }
            out.write(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
    }

	public static void saveModuleFromCurrentModel(Object obj) {
        mxCell cell = (mxCell) obj;
        Object[] outgoing = graph.getOutgoingEdges(cell);
        
        if (outgoing.length > 0) {
            Object targetCell = graph.getModel().getTerminal(outgoing[outgoing.length - 1], false);
            mxCell targetCell2 = (mxCell) targetCell;

            nodeNamesForGraphSync[treeSyncNodeCount] = (String) targetCell2.getValue();
            treeSyncNodeCount++;

            saveModuleFromCurrentModelSecondStep(targetCell);
        }
    }

    public static void saveModuleFromCurrentModelSecondStep(Object obj) {
        mxCell cell = (mxCell) obj;
        Object[] outgoing = graph.getOutgoingEdges(cell);

        if (outgoing.length > 0) {
            for (int i = 0; i < outgoing.length; i++) {
                Object targetCell = graph.getModel().getTerminal(outgoing[i], false);
                mxCell targetCell2 = (mxCell) targetCell;

                Object sourceCell = graph.getModel().getTerminal(outgoing[i], true);
                mxCell sourceCell2 = (mxCell) sourceCell;

                nodeNamesForGraphSync[treeSyncNodeCount] =
                        targetCell2.getValue() + "-" + sourceCell2.getValue() + "-" + "hasparent";
                treeSyncNodeCount++;

                saveModuleFromCurrentModelSecondStep(targetCell);
            }
        }
    }
    
    public static void saveModuleFromCurrentModelAsXML(Object obj, String fileName) {
        mxCell cell = (mxCell) obj;
        Document calendarDOMDoc = null;
        try {
            DOMImplementation domImpl =
                    DocumentBuilderFactory.newInstance().newDocumentBuilder().getDOMImplementation();

            calendarDOMDoc = domImpl.createDocument(null, "start", null);

        } 
        catch (ParserConfigurationException e1) {
            e1.printStackTrace(System.err);
        } 
        catch (DOMException e2) {
            e2.printStackTrace(System.err);
        }

        calendarDOMDoc.getDocumentElement().appendChild(JtreeToGraphGeneral.childNodes(calendarDOMDoc, cell));

        try {
        	saveToXMLFile(calendarDOMDoc, fileName + ".xml");

        } 
        catch (TransformerException ex) {
            Logger.getLogger(ODMEEditor.class.getName()).log(Level.SEVERE, null, ex);
        }
    }
    
    public static Element saveAllTreeNodes(Document thisDoc, TreeNode thisTreeNode) {
        Element thisElement = null;
        String nodeName = ((DefaultMutableTreeNode) thisTreeNode).getUserObject().toString();
        thisElement = thisDoc.createElement(nodeName);

        if (thisTreeNode.getChildCount() >= 0) {
            for (Enumeration<?> e = thisTreeNode.children(); e.hasMoreElements(); ) {
                TreeNode n = (TreeNode) e.nextElement();
                thisElement.appendChild(saveAllTreeNodes(thisDoc, n));
            }
        }
        return thisElement;
    }
}
