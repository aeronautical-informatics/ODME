package odme.odmeeditor;

import odme.behaviour.Behaviour;

import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import java.awt.Component;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;



public class PanelSplitor {
	
    public static int dividerLocation = 0;
    private JSplitPane projectPane, grapConsole, graphtree, variableAndCOnstraint,variableAndBehaviour, xml, graphVariable;
    
    
    private JSplitPane createSpliPane(int orientation, Component leftComponent,Component rightComponent, int dividerLocation) {
    	
    	JSplitPane pane = new JSplitPane(orientation, leftComponent, rightComponent);
    	pane.setOneTouchExpandable(true);
    	pane.setDividerLocation(dividerLocation); // define project Explorer height
    	pane.setDividerSize(6); // width of the line which split the window
    	pane.setBorder(null);
        
    	return pane;
    }
    
    public JSplitPane addSplitor(ProjectTree projectPanel, DynamicTree treePanel,
                                 GraphWindow graphWindow, Console console,
                                 Variable scenarioVariable, Behaviour scenarioBehaviour,
                                 Constraint scenarioConstraint, JTabbedPane tabbedPane) {
    	
    	projectPane = createSpliPane(JSplitPane.VERTICAL_SPLIT, projectPanel, treePanel, 250);
    	grapConsole = createSpliPane(JSplitPane.VERTICAL_SPLIT, graphWindow, console, 750);
    	graphtree = createSpliPane(JSplitPane.HORIZONTAL_SPLIT, projectPane, grapConsole, 200);
    	graphtreeFunc();
    	variableAndBehaviour =  createSpliPane(JSplitPane.VERTICAL_SPLIT, scenarioVariable, scenarioBehaviour, 150);
//    	variableAndCOnstraint = createSpliPane(JSplitPane.VERTICAL_SPLIT, scenarioVariable, behaviourVariable,scenarioConstraint, 150);
    	variableAndCOnstraint = createSpliPane(JSplitPane.VERTICAL_SPLIT, variableAndBehaviour,scenarioConstraint, 150);
    	xml = createSpliPane(JSplitPane.VERTICAL_SPLIT, variableAndCOnstraint, tabbedPane, 300);
    	graphVariable = createSpliPane(JSplitPane.HORIZONTAL_SPLIT, graphtree, xml, 1400);

        return graphVariable;
    }
    
    /**
     * Extended layout including Distribution, InterEntityConstraints and IntraEntityConstraint panels.
     */
    public JSplitPane addSplitor(ProjectTree projectPanel, DynamicTree treePanel,
                                 GraphWindow graphWindow, Console console,
                                 Variable scenarioVariable, Distribution scenarioDistribution,
                                 Behaviour scenarioBehaviour,
                                 InterEntityConstraints scenarioInterEntity,
                                 IntraEntityConstraint scenarioIntraEntity,
                                 JTabbedPane tabbedPane) {

        projectPane = createSpliPane(JSplitPane.VERTICAL_SPLIT, projectPanel, treePanel, 250);
        grapConsole = createSpliPane(JSplitPane.VERTICAL_SPLIT, graphWindow, console, 750);
        graphtree   = createSpliPane(JSplitPane.HORIZONTAL_SPLIT, projectPane, grapConsole, 200);
        graphtreeFunc();

        xml = rightPane(scenarioVariable, scenarioDistribution, scenarioBehaviour,
                scenarioIntraEntity, scenarioInterEntity, tabbedPane);
        graphVariable = createSpliPane(JSplitPane.HORIZONTAL_SPLIT, graphtree, xml, 1400);

        return graphVariable;
    }

    JSplitPane rightPane(Component variables, Component distribution, Component behaviour,
                         Component intra, Component inter, JTabbedPane tabs) {
        // Keep the distribution model available for project and mode changes, but omit its entire split.
        boolean showDistribution = HiddenFunction.DISTRIBUTION_TABLE.isVisible();
        Component first = showDistribution
                ? createSpliPane(JSplitPane.VERTICAL_SPLIT, variables, distribution, 120)
                : variables;
        var withBehaviour = createSpliPane(JSplitPane.VERTICAL_SPLIT, first, behaviour, showDistribution ? 250 : 140);
        var withIntra = createSpliPane(JSplitPane.VERTICAL_SPLIT, withBehaviour, intra, showDistribution ? 380 : 280);
        var withInter = createSpliPane(JSplitPane.VERTICAL_SPLIT, withIntra, inter, showDistribution ? 500 : 420);
        return createSpliPane(JSplitPane.VERTICAL_SPLIT, withInter, tabs, showDistribution ? 620 : 560);
    }

    private void graphtreeFunc() {
    	dividerLocation = graphtree.getDividerLocation();
        graphtree.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, new PropertyChangeListener() {
        	@Override
        	public void propertyChange(PropertyChangeEvent evt) {
        		SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                	dividerLocation = graphtree.getDividerLocation();
                	}
                });
        		}
        	});
    }
}
