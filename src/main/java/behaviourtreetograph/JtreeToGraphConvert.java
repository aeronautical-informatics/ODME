package behaviourtreetograph;

import odme.core.EditorContext;
import javax.swing.JOptionPane;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import odme.odmeeditor.OperationalScenarios;
import com.mxgraph.model.mxCell;
import odme.behaviour.ODMEBehaviourEditor;
import odme.core.FileConvertion;

import odme.odmeeditor.DynamicTree;
import odme.odmeeditor.ODMEEditor;
import org.w3c.dom.DOMException;
import org.w3c.dom.DOMImplementation;
import org.w3c.dom.Document;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.TransformerException;
import java.io.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Scanner;
import java.util.logging.Level;
import java.util.logging.Logger;

//import static behaviourtreetograph.JtreeToGraphModify.modifiyBehaviourXML;
import static behaviourtreetograph.JTreeToGraphBehaviour.benhaviourGraph;
import static odme.behaviour.BehaviourToTree.selectedScenario;
//import static odme.jtreetograph.JtreeToGraphGeneral.childNodes;
import static odme.jtreetograph.JtreeToGraphVariables.*;


public class JtreeToGraphConvert {

    public static void nodeToRootPathVar(mxCell cell) {
        Object[] incoming = benhaviourGraph.getIncomingEdges(cell);
        if (incoming.length != 0) {
            Object source = benhaviourGraph.getModel().getTerminal(incoming[incoming.length - 1], true);
            mxCell sourceCell = (mxCell) source;
            pathToRoot.add((String) sourceCell.getValue());
            nodeToRootPathVar(sourceCell);
        }
    }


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
            TreePath treePathForVariable = JtreeToGraphGeneral.getTreeNodePath(stringArrayRev);
            
            DefaultMutableTreeNode currentNode =
                    (DefaultMutableTreeNode) (treePathForVariable.getLastPathComponent());

            // -------------------------------------------------------
            TreeNode[] nodes = currentNode.getPath();

            String[] nodesToSelectedNode = new String[100];
            String variables = "";
            int b = 0;

            for (TreePath key : DynamicTree.varMap.keySet()) {
                int a = 0;

                for (String value : DynamicTree.varMap.get(key)) {

                    DefaultMutableTreeNode currentNode2 =
                            (DefaultMutableTreeNode) (key.getLastPathComponent());

                    TreeNode[] nodes2 = currentNode2.getPath();

                    if (nodes.length == nodes2.length) {
                        int aa = 1;
                        for (int i = 0; i < nodes.length; i++) {
                            if (!nodes[i].toString().equals(nodes2[i].toString())) {
                                aa = 0;
                                break;
                            } 
                        }
                        a = aa;
                    }

                    if (a == 1) {
                        nodesToSelectedNode[b] = value;
                        b++;
                    }
                }
            }

            // java 8 way null removal
            nodesToSelectedNode =
                    Arrays.stream(nodesToSelectedNode).filter(s -> (s != null && s.length() > 0))
                            .toArray(String[]::new);

            for (String value : nodesToSelectedNode) {
                variables = variables + "<" + value + "Var/>" + "\n";
            }

            // treePathForVariable
            FileConvertion fileConversion = new FileConvertion();
            fileConversion.variableAdditionToNode(treePathForVariable, variables);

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

            TreePath treePathForVariable = JtreeToGraphGeneral.getTreeNodePath(stringArrayRev);
            DefaultMutableTreeNode currentNode =
                    (DefaultMutableTreeNode) (treePathForVariable.getLastPathComponent());

            // -------------------------------------------------------
            TreeNode[] nodes = currentNode.getPath();

            String[] nodesToSelectedNode = new String[100];

            String variables = "";
            int b = 0;

            for (TreePath key : DynamicTree.constraintsList.keySet()) {
                int a = 0;

                for (String value : DynamicTree.constraintsList.get(key)) {
                    DefaultMutableTreeNode currentNode2 =
                            (DefaultMutableTreeNode) (key.getLastPathComponent());

                    TreeNode[] nodes2 = currentNode2.getPath();

                    if (nodes.length == nodes2.length) {
                        int aa = 1;
                        for (int i = 0; i < nodes.length; i++) {
                            if (!nodes[i].toString().equals(nodes2[i].toString())) {
                                aa = 0;
                                break;
                            } 
                        }
                        a = aa;
                    }

                    if (a == 1) {
                        nodesToSelectedNode[b] = value;
                        b++;
                    }
                }
            }

            // java 8 way null removal
            nodesToSelectedNode =
                    Arrays.stream(nodesToSelectedNode).filter(s -> (s != null && s.length() > 0))
                            .toArray(String[]::new);

            for (String value : nodesToSelectedNode) {
                variables = variables + "<" + value + "Con/>" + "\n";
            }

            // treePathForVariable
            if (variables.length() > 8) {
                FileConvertion fileConversion = new FileConvertion();
                fileConversion.constraintAdditionToNode(selectedNode,
                        variables); // sending treePath is correct way, the
                // above one. have to check.
            }
            pathToRoot.clear();
        }
    }
    // end of solving sequence problem--------------------------------------
    
    public static void nodeToRootPath(mxCell cell) {
        Object[] incoming = benhaviourGraph.getIncomingEdges(cell);
        if (incoming.length != 0) {
            Object source = benhaviourGraph.getModel().getTerminal(incoming[incoming.length - 1], true);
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
        Object[] cells = benhaviourGraph.getChildVertices(benhaviourGraph.getDefaultParent());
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

        Object[] cells = benhaviourGraph.getChildVertices(benhaviourGraph.getDefaultParent());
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

    //check it later now i comment it and use previous code
    public static boolean behaviourGraphToXML() {
        Object[] cells = benhaviourGraph.getChildVertices(benhaviourGraph.getDefaultParent());
        mxCell rootcell = null;

        Object cell = benhaviourGraph.getDefaultParent();
        mxCell ce = (mxCell)cell;

//        because cells donot have root value therefore it is null set root value first then call this function.
        for (Object c : cells) {
            mxCell cell2 = (mxCell) c; // casting
            if (cell2.isVertex()) {
                String val = cell2.getId();
                if (val.equals("rootnode")) {
                    rootcell = cell2;
                }
            }
        }

        Document calendarDOMDoc = null;
        try {
            calendarDOMDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();

        }
        catch (ParserConfigurationException e1) {
            e1.printStackTrace(System.err);
        }
        catch (DOMException e2) {
            e2.printStackTrace(System.err);
        }

        if (rootcell == null) {
            throw new IllegalStateException("Behaviour graph does not contain a root node");
        }
        calendarDOMDoc.appendChild(JtreeToGraphGeneral.behaviourChildNodes(calendarDOMDoc, rootcell));

        try {
            String path = new String();

            path = EditorContext.getInstance().getFileLocation() + "/" + EditorContext.getInstance().getProjName() +  "/" + selectedScenario   + "/behaviourxml.xml";

            if (!JtreeToGraphSave.saveToXMLFile(calendarDOMDoc, path)) {
                throw new TransformerException("Could not save " + path);
            }
        }
        catch (TransformerException ex) {
            Logger.getLogger(ODMEEditor.class.getName()).log(Level.SEVERE, null, ex);
            JOptionPane.showMessageDialog(null, ex.getMessage(), "Save", JOptionPane.ERROR_MESSAGE);
            return false;
        }

        // converting XML tags according to requirement.
        return JtreeToGraphModify.modifiyXMLFile();

    }

    public static boolean mergeBehaviourWithXSD() {
        String title = "Merge Behaviour with XSD File";
        if (selectedScenario == null || selectedScenario.isBlank()) {
            JOptionPane.showMessageDialog(null, "Choose a scenario from Sync Behaviour first.", title,
                    JOptionPane.WARNING_MESSAGE);
            return false;
        }
        try {
            Path project = Path.of(EditorContext.getInstance().getProjectDir());
            Path folder = project.resolve(selectedScenario);
            Path output = folder.resolve("OutputBehaviourxml.xml");
            var data = OperationalScenarios.load(project);
            var labels = data.scenarioLabels();
            String current = BehaviourXmlWorkflow.readTreeName(output);
            var name = new JTextField(current, 28);
            var scenario = new JComboBox<String>();
            scenario.addItem("");
            labels.forEach(scenario::addItem);
            scenario.setSelectedIndex(data.treeOwner(current) + 1);
            Object[] fields = {"Behavior tree name *", name, "Operational scenario (optional)", scenario};
            while (JOptionPane.showConfirmDialog(null, fields, title, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
                String tree = name.getText().strip();
                if (tree.isEmpty()) {
                    JOptionPane.showMessageDialog(null, "Enter a behavior tree name.", title, JOptionPane.WARNING_MESSAGE);
                    continue;
                }
                int selected = scenario.getSelectedIndex() - 1;
                int owner = data.treeOwner(tree);
                if (owner >= 0 && owner != selected) {
                    String question = selected < 0 ? "Remove the link from " + labels.get(owner) + "?"
                            : "Move the link from " + labels.get(owner) + " to " + labels.get(selected) + "?";
                    if (JOptionPane.showConfirmDialog(null, tree + "\n" + question, title,
                            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) continue;
                }
                BehaviourXmlWorkflow.mergeIntoScenario(folder.resolve("xmlforxsd.xml"), output,
                        folder.resolve("MergedXMLforxsd.xml"), data, tree, selected);
                return true;
            }
        } catch (Exception exception) {
            JOptionPane.showMessageDialog(null, "Could not merge the behavior tree.\n" + exception.getMessage(),
                    title, JOptionPane.ERROR_MESSAGE);
        }
        return false;
    }
}
