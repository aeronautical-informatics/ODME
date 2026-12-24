package odme.jtreetograph;

import odme.core.EditorContext;
import com.mxgraph.model.mxCell;

import odme.behaviour.ODMEBehaviourEditor;
import odme.core.FileConvertion;
import odme.odmeeditor.DynamicTree;
import odme.odmeeditor.ODMEEditor;

import static behaviourtreetograph.JTreeToGraphBehaviour.benhaviourGraph;
import static odme.jtreetograph.JtreeToGraphGeneral.childNodes;
import static odme.jtreetograph.JtreeToGraphVariables.*;
import static odme.behaviour.BehaviourToTree.selectedScenario;

import java.nio.file.Path;
import java.util.function.Function;
import org.w3c.dom.Element;
import javax.xml.transform.stream.StreamResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.TransformerException;

import org.w3c.dom.DOMException;
import org.w3c.dom.DOMImplementation;
import org.w3c.dom.Document;

public class JtreeToGraphConvert {

    public static void nodeToRootPathVar(mxCell cell) {
        Object[] incoming = graph.getIncomingEdges(cell);
        if (incoming.length != 0) {
            Object source = graph.getModel().getTerminal(incoming[incoming.length - 1], true);
            mxCell sourceCell = (mxCell) source;
            pathToRoot.add((String) sourceCell.getValue());
            nodeToRootPathVar(sourceCell);
        }
    }

    public static void rootToEndNodeVariable() {
        Object[] cells = graph.getChildVertices(graph.getDefaultParent());
        mxCell rootcell = null;

        for (Object c : cells) {
            mxCell cell2 = (mxCell) c;
            if (cell2.isVertex()) {
                String val = cell2.getId();
                if (val.equals("rootnode")) {
                    rootcell = cell2;
                }
            }
        }

        if (rootcell != null) {
            JtreeToGraphNext.nextChildNodeForVariable(rootcell);
            rootToEndVariableAddition(rootcell);
        }
    }

//    public static void rootToEndNodeBehaviour() { // Author: Vadece Kamdem
//        Object[] cells = graph.getChildVertices(graph.getDefaultParent());
//        mxCell rootcell = null;
//
//        for (Object c : cells) {
//            mxCell cell2 = (mxCell) c;
//            if (cell2.isVertex()) {
//                String val = cell2.getId();
//                if (val.equals("rootnode")) {
//                    rootcell = cell2;
//                }
//            }
//        }
//
//        if (rootcell != null) {
////            JtreeToGraphNext.nextChildNodeForBehaviour(rootcell);
//            rootToEndBehaviourAddition(rootcell);
//        }
//    }

    public static void rootToEndVariableAddition(mxCell varCell) {
        if (varCell.isVertex()) {
            pathToRoot.add((String) varCell.getValue());
            nodeToRootPathVar(varCell);

            String[] stringArray = pathToRoot.toArray(new String[0]);
            ArrayList<String> pathToRootRev = new ArrayList<String>();

            for (int i = stringArray.length - 1; i >= 0; i--) {
                pathToRootRev.add(stringArray[i]);
            }

            String[] stringArrayRev = pathToRootRev.toArray(new String[0]);
            String[] nodeVariables = DynamicTree.getMetadataValues(DynamicTree.varMap, stringArrayRev);
            if (nodeVariables.length == 0) {
                pathToRoot.clear();
                return;
            }

            StringBuilder variables = new StringBuilder();
            for (String value : nodeVariables) {
                variables.append("<").append(value).append("Var/>").append("\n");
            }

            FileConvertion fileConversion = new FileConvertion();
            fileConversion.variableAdditionToNode(new TreePath(stringArrayRev), variables.toString());

            pathToRoot.clear();
        }
    }

    public static void rootToEndBehaviourAddition(mxCell varCell) { // Author: Vadece Kamdem
        if (varCell.isVertex()) {
            pathToRoot.add((String) varCell.getValue());
            nodeToRootPathVar(varCell);

            String[] stringArray = pathToRoot.toArray(new String[0]);
            ArrayList<String> pathToRootRev = new ArrayList<String>();

            for (int i = stringArray.length - 1; i >= 0; i--) {
                pathToRootRev.add(stringArray[i]);
            }

            String[] stringArrayRev = pathToRootRev.toArray(new String[0]);
            String[] nodeBehaviours = DynamicTree.getMetadataValues(DynamicTree.behavioursList, stringArrayRev);
            if (nodeBehaviours.length == 0) {
                pathToRoot.clear();
                return;
            }

            StringBuilder variables = new StringBuilder();
            for (String value : nodeBehaviours) {
                variables.append("<").append(value).append("Behaviour/>").append("\n");
            }

            FileConvertion fileConversion = new FileConvertion();
            fileConversion.behaviourAdditionToNode(new TreePath(stringArrayRev), variables.toString());

            pathToRoot.clear();
        }
    }

    // start of constraint addition
    public static void rootToEndConstraintAddition(mxCell varCell) {
        if (varCell.isVertex()) {
            String selectedNode = (String) varCell.getValue();

            pathToRoot.add((String) varCell.getValue());
            nodeToRootPathVar(varCell);

            String[] stringArray = pathToRoot.toArray(new String[0]);
            ArrayList<String> pathToRootRev = new ArrayList<String>();

            for (int i = stringArray.length - 1; i >= 0; i--) {
                pathToRootRev.add(stringArray[i]);
            }

            String[] stringArrayRev = pathToRootRev.toArray(new String[0]);
            String[] nodeConstraints = DynamicTree.getMetadataValues(DynamicTree.constraintsList, stringArrayRev);
            if (nodeConstraints.length == 0) {
                pathToRoot.clear();
                return;
            }

            StringBuilder variables = new StringBuilder();
            for (String value : nodeConstraints) {
                variables.append("<").append(value).append("Con/>").append("\n");
            }

            if (variables.length() > 0) {
                FileConvertion fileConversion = new FileConvertion();
                fileConversion.constraintAdditionToNode(new TreePath(stringArrayRev), variables.toString());
            }
            pathToRoot.clear();
        }
    }
    // end of solving sequence problem--------------------------------------
    
    public static void nodeToRootPath(mxCell cell) {
        Object[] incoming = graph.getIncomingEdges(cell);
        if (incoming.length != 0) {
            Object source = graph.getModel().getTerminal(incoming[incoming.length - 1], true);
            mxCell sourceCell = (mxCell) source;
            path.add((String) sourceCell.getValue());
            nodeToRootPath(sourceCell);
        }
    }

    public static void nodeToRootPathBehavior(mxCell cell) {
        Object[] incoming = benhaviourGraph.getIncomingEdges(cell);
        if (incoming.length != 0) {
            Object source = benhaviourGraph.getModel().getTerminal(incoming[incoming.length - 1], true);
            mxCell sourceCell = (mxCell) source;
            behaviourPath.add((String) sourceCell.getValue());
            System.out.println("JtreeToGraphConvert in nodeToRootPathBehavior path =  " + behaviourPath.toString());
            nodeToRootPathBehavior(sourceCell);
        }
    }

 // for solving sequence problem--------------------------------------
    public static void rootToEndNodeSequenceSolve() {
        Object[] cells = graph.getChildVertices(graph.getDefaultParent());
        mxCell rootcell = null;

        for (Object c : cells) {
            mxCell cell2 = (mxCell) c; // casting
            if (cell2.isVertex()) {
                String val = cell2.getId();
                if (val.equals("rootnode")) {
                    rootcell = cell2;
                }
            }
        } // end of for

        if (rootcell != null) {
            JtreeToGraphNext.nextChild(rootcell);
        }
    }
    
 // this function is used by other caller for inserting node in specific position
    public static mxCell rootToSelectedNode(String[] nodesToSelectedNodeOrg) {
        nodesToSelectedNode = nodesToSelectedNodeOrg;
        totalNodes = nodesToSelectedNode.length;
        nodeReached = 1; // 1 because rootnode is reached by default

        Object[] cells = graph.getChildVertices(graph.getDefaultParent());
        mxCell rootcell = null;

        for (Object c : cells) {
            mxCell cell2 = (mxCell) c; // casting
            if (cell2.isVertex()) {
                String val = cell2.getId();
                if (val.equals("rootnode")) {
                    rootcell = cell2;
                }

            }
        } // end of for

        if (rootcell != null) {
            JtreeToGraphNext.nextChildNodeInPath(rootcell); // important func call
        }

        if (totalNodes == 1) {
            return rootcell;
        } 
        else {
            return lastNodeInPath;
        }
    }
    
    private static void writeTree(String filename, Function<Document, Element> tree) {
        Path path = Path.of(EditorContext.getInstance().getWorkingDir(), filename);
        JtreeToGraphSave.writeProjectFile(path, out -> {
            var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            var start = doc.createElement("start");
            doc.appendChild(start);
            start.appendChild(tree.apply(doc));
            JtreeToGraphSave.transform(doc, new StreamResult(out));
        });
    }

    public static void graphToXML() {
        writeTree("graphxml.xml", doc -> childNodes(doc, JtreeToGraphGeneral.getRootNode()));
        JtreeToGraphModify.modifyXmlOutput();
    }

    public static void behaviourGraphToXML() {

        Object[] cells = benhaviourGraph.getChildVertices(benhaviourGraph.getDefaultParent());
        mxCell rootcell = null;

        Object cell = benhaviourGraph.getDefaultParent();
        mxCell ce = (mxCell)cell;

//        because cells donot have root value therefore it is null set root value first then call this function.
        for (Object c : cells) {
            mxCell cell2 = (mxCell) c; // casting
//            System.out.println("cell2.getValue = "+cell2.getValue());
            if (cell2.isVertex()) {
                String val = cell2.getId();
                if (val.equals("rootnode")) {
                    rootcell = cell2;
                }
            }
        }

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

        calendarDOMDoc.getDocumentElement().appendChild(JtreeToGraphGeneral.behaviourChildNodes(calendarDOMDoc, rootcell));

        try {
            String path = new String();

            path = EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() +  "/" + selectedScenario   + "/behaviourxml.xml";

            JtreeToGraphSave.saveToXMLFile(calendarDOMDoc, path);
        }
        catch (TransformerException ex) {
            Logger.getLogger(ODMEEditor.class.getName()).log(Level.SEVERE, null, ex);
        }

        // converting XML tags according to requirement.
//        JtreeToGraphModify.modifiyBehaviourXML();

    }


    public static void graphToXMLWithUniformity() {
        writeTree("graphxmluniformity.xml", doc ->
                JtreeToGraphGeneral.childNodesWithUniformity(doc, JtreeToGraphGeneral.getRootNode()));
    }

    public static void convertTreeToXML() {
        writeTree("projectTree.xml", doc -> JtreeToGraphSave.saveAllTreeNodes(doc,
                (TreeNode) ODMEEditor.projectPanel.projectTree.getModel().getRoot()));
        JtreeToGraphModify.modifyXmlOutputSES();
    }
}
