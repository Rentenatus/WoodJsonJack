/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.model.JackTreeModel;
import java.util.List;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * Tests for the counterpart lines of the link overlay in diff mode (concept
 * docs/concepts/CONCEPT_TreeDiffView.md §13): a line is computed for a selected ours node only
 * when its theirs counterpart sits more than one row height away (shifted trees) and both ends
 * are visible; parallel trees produce no line; multi-selection produces a bundle; a closed diff
 * produces nothing.
 *
 * @author Janusch Rentenatus
 */
public class DiffLinkOverlayNGTest {

    private static EditTree importTree(String json) throws Exception {
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(json, JsonDebugLevel.SIMPLE), "this");
    }

    private static EditNodeAbstract findById(EditNodeAbstract node, String objektId) {
        if (objektId.equals(node.getObjektId())) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            final EditNodeAbstract hit = findById(node.getChildAt(i), objektId);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static JackEditTreeContainer newContainer(EditTree left) {
        final JackEditTreeContainer container = new JackEditTreeContainer(new JackMasterControl(), "this", "this");
        container.getLeftTree().getTree().setModel(new JackTreeModel(left));
        return container;
    }

    private static void layout(JackEditTreeContainer container) {
        final JTree leftTree = container.getLeftTree().getTree();
        final JTree rightTree = container.getRightTree().getTree();
        leftTree.setSize(400, 800);
        rightTree.setSize(400, 800);
        for (int i = 0; i < leftTree.getRowCount(); i++) {
            leftTree.expandRow(i);
        }
        for (int i = 0; i < rightTree.getRowCount(); i++) {
            rightTree.expandRow(i);
        }
    }

    private static void select(JTree tree, EditNodeAbstract node) {
        final JackTreeModel model = (JackTreeModel) tree.getModel();
        final DefaultMutableTreeNode sw = model.findNodeByIdAndRange(
                node.getEditId(), node.getLeftRange(), node.getTimesRange());
        assertNotNull(sw, "swing node of " + node.getName());
        tree.setSelectionPath(new TreePath(sw.getPath()));
    }

    private static void select(JTree tree, EditNodeAbstract... nodes) {
        final TreePath[] paths = new TreePath[nodes.length];
        final JackTreeModel model = (JackTreeModel) tree.getModel();
        for (int i = 0; i < nodes.length; i++) {
            final DefaultMutableTreeNode sw = model.findNodeByIdAndRange(
                    nodes[i].getEditId(), nodes[i].getLeftRange(), nodes[i].getTimesRange());
            assertNotNull(sw, "swing node of " + nodes[i].getName());
            paths[i] = new TreePath(sw.getPath());
        }
        tree.setSelectionPaths(paths);
    }

    /**
     * Shifted trees: ours carries three padding rows before the shared object, theirs starts with
     * it - the counterpart sits more than one row height away, so a line pair is computed.
     */
    @Test
    public void shiftedTreesProduceCounterpartLine() throws Exception {
        final EditTree ours = importTree("{\"pad1\": 1, \"pad2\": 2, \"pad3\": 3,"
                + " \"shared\": {\"_woodObjectId\": \"5\", \"text\": \"A\"}}");
        final EditTree theirs = importTree("{\"shared\": {\"_woodObjectId\": \"5\", \"text\": \"B\"}}");
        final JackEditTreeContainer container = newContainer(ours);
        final DiffViewController diff = container.getDiffController();
        diff.open(ours, theirs.getRoot(), DiffViewController.Kind.W2);
        assertTrue(diff.isOpen());
        layout(container);

        final EditNodeAbstract shared = findById(ours.getRoot(), "5");
        assertNotNull(shared);
        select(container.getLeftTree().getTree(), shared);

        final List<java.awt.Rectangle[]> pairs = diff.diffLinePairs(container.getLeftTree().getTree());
        assertEquals(pairs.size(), 1, "shifted counterpart: exactly one line pair");
        assertTrue(pairs.get(0)[0].y != pairs.get(0)[1].y, "the two ends are on different rows");
    }

    /**
     * Parallel trees: same structure, counterpart on the same row - no line, the selection plus
     * the diff marks already say it (a line would only cover text).
     */
    @Test
    public void parallelTreesProduceNoLine() throws Exception {
        final EditTree ours = importTree("{\"pad1\": 1, \"shared\": {\"_woodObjectId\": \"5\", \"text\": \"A\"}}");
        final EditTree theirs = importTree("{\"pad1\": 1, \"shared\": {\"_woodObjectId\": \"5\", \"text\": \"B\"}}");
        final JackEditTreeContainer container = newContainer(ours);
        final DiffViewController diff = container.getDiffController();
        diff.open(ours, theirs.getRoot(), DiffViewController.Kind.W2);
        layout(container);

        select(container.getLeftTree().getTree(), findById(ours.getRoot(), "5"));

        assertTrue(diff.diffLinePairs(container.getLeftTree().getTree()).isEmpty(),
                "parallel trees: counterpart on the same row, no line");
    }

    /**
     * Multi-selection draws a bundle: one line per shifted counterpart.
     */
    @Test
    public void multiSelectionDrawsBundle() throws Exception {
        final EditTree ours = importTree("{\"p1\": 1, \"p2\": 2, \"p3\": 3,"
                + " \"a\": {\"_woodObjectId\": \"5\"}, \"b\": {\"_woodObjectId\": \"6\"}}");
        final EditTree theirs = importTree("{\"a\": {\"_woodObjectId\": \"5\"}, \"b\": {\"_woodObjectId\": \"6\"}}");
        final JackEditTreeContainer container = newContainer(ours);
        final DiffViewController diff = container.getDiffController();
        diff.open(ours, theirs.getRoot(), DiffViewController.Kind.W2);
        layout(container);

        select(container.getLeftTree().getTree(), findById(ours.getRoot(), "5"), findById(ours.getRoot(), "6"));

        assertEquals(diff.diffLinePairs(container.getLeftTree().getTree()).size(), 2,
                "two shifted counterparts: bundle of two lines");
    }

    /**
     * Closed diff: no lines. And a selection without counterpart (unmapped node) draws nothing.
     */
    @Test
    public void closedDiffAndUnmappedSelectionProduceNothing() throws Exception {
        final EditTree ours = importTree("{\"p1\": 1, \"p2\": 2, \"p3\": 3,"
                + " \"only\": {\"_woodObjectId\": \"7\"}}");
        final EditTree theirs = importTree("{\"other\": {\"_woodObjectId\": \"9\"}}");
        final JackEditTreeContainer container = newContainer(ours);
        final DiffViewController diff = container.getDiffController();
        diff.open(ours, theirs.getRoot(), DiffViewController.Kind.W2);
        layout(container);

        select(container.getLeftTree().getTree(), findById(ours.getRoot(), "7"));
        assertTrue(diff.diffLinePairs(container.getLeftTree().getTree()).isEmpty(),
                "no counterpart in theirs: no line");

        diff.close();
        assertTrue(diff.diffLinePairs(container.getLeftTree().getTree()).isEmpty(),
                "closed diff: no lines");
    }
}
