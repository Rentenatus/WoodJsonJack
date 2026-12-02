/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.model.JackTreeModel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * Tests for the Dependencies pane mode (concept CONCEPT_ObjectPane_WoodLinks.md §11):
 * a click on a link stub in the left tree selects the target in the right tree (same file:
 * no model swap; cross-file: right tree model switches), dangling links only set the status
 * label and never clear the right selection, the sync is debounced but flushable, and the
 * back stack restores the previous right-pane model.
 *
 * @author Janusch Rentenatus
 */
public class DependenciesPaneControllerNGTest {

    private static Path tempDir;

    @BeforeClass
    public static void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("dependencies-pane");
    }

    @AfterClass
    public static void removeTempDir() throws IOException {
        if (tempDir != null) {
            for (Path child : Files.list(tempDir).toList()) {
                Files.deleteIfExists(child);
            }
            Files.deleteIfExists(tempDir);
        }
    }

    private static EditTree importTree(String json) throws Exception {
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(json, JsonDebugLevel.SIMPLE), "this");
    }

    private static EditNodeAbstract findStub(EditNodeAbstract node) {
        if (node.isLinkReference() && node.getLinkTarget() != null && !node.getLinkTarget().isEmpty()) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            final EditNodeAbstract hit = findStub(node.getChildAt(i));
            if (hit != null) {
                return hit;
            }
        }
        return null;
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

    private static JackEditTreeContainer newContainer(JackMasterControl master, EditTree left) {
        final JackEditTreeContainer container = new JackEditTreeContainer(master, "this", "this");
        container.getLeftTree().getTree().setModel(new JackTreeModel(left));
        return container;
    }

    private static void select(JTree tree, EditNodeAbstract node) {
        final JackTreeModel model = (JackTreeModel) tree.getModel();
        final DefaultMutableTreeNode sw = model.findNodeByIdAndRange(
                node.getEditId(), node.getLeftRange(), node.getTimesRange());
        assertNotNull(sw, "swing node of " + node.getName());
        tree.setSelectionPath(new TreePath(sw.getPath()));
    }

    private static EditNodeAbstract selectedNode(JTree tree) {
        final TreePath[] paths = tree.getSelectionPaths();
        if (paths == null || paths.length == 0) {
            return null;
        }
        return (EditNodeAbstract) ((DefaultMutableTreeNode) paths[0].getLastPathComponent()).getUserObject();
    }

    /**
     * Same-file link (this::5): click on the stub selects the target in the right pane WITHOUT
     * a model swap.
     */
    @Test
    public void sameFileLinkSelectsTargetWithoutModelSwap() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree left = importTree("{\"shared\": {\"_woodObjectId\": \"5\", \"text\": \"B\"},"
                + " \"ref\": {\"_woodLink\": \"this::5\"}}");
        final JackEditTreeContainer container = newContainer(master, left);
        final DependenciesPaneController controller = container.getDependenciesController();
        controller.setSyncDelayMs(60_000); // deterministic: flush() drives the sync, no EDT timer race
        controller.activate();

        final EditNodeAbstract stub = findStub(left.getRoot());
        final EditNodeAbstract target = findById(left.getRoot(), "5");
        assertNotNull(stub);
        assertNotNull(target);

        select(container.getLeftTree().getTree(), stub);
        controller.flush();

        assertSame(selectedNode(container.getRightTree().getTree()), target,
                "the right pane selects the link target");
        assertTrue(container.getRightTree().getTree().getModel() instanceof JackTreeModel);
        assertSame(((JackTreeModel) container.getRightTree().getTree().getModel()).getEditTree(), left,
                "same-file target: the right pane shows the same tree");
        final TreeModel rightModelAfterFirst = container.getRightTree().getTree().getModel();

        // a second click on another stub of the same file reuses the model - no swap, no rebuild
        select(container.getLeftTree().getTree(), stub);
        controller.flush();
        assertSame(container.getRightTree().getTree().getModel(), rightModelAfterFirst,
                "repeated same-file sync: model instance reused");
        assertEquals(controller.getCurrentStub(), stub);
        assertEquals(controller.getCurrentTarget(), target);
        assertFalse(controller.getStatusText().contains("unresolved"));
    }

    /**
     * Dangling link: the right pane keeps its selection (no flicker), the message goes to the
     * status label only.
     */
    @Test
    public void danglingLinkKeepsRightSelectionAndSetsStatus() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree left = importTree("{\"ref\": {\"_woodLink\": \"this::99\"}}");
        final JackEditTreeContainer container = newContainer(master, left);
        final DependenciesPaneController controller = container.getDependenciesController();
        controller.setSyncDelayMs(60_000); // deterministic: flush() drives the sync, no EDT timer race
        controller.activate();

        final TreeModel rightModelBefore = container.getRightTree().getTree().getModel();
        final EditNodeAbstract stub = findStub(left.getRoot());
        assertNotNull(stub);

        select(container.getLeftTree().getTree(), stub);
        controller.flush();

        assertNull(selectedNode(container.getRightTree().getTree()), "right pane selection untouched");
        assertSame(container.getRightTree().getTree().getModel(), rightModelBefore, "no model swap on dangling");
        assertTrue(controller.getStatusText().contains("unresolved: this::99"),
                "status label carries the message: " + controller.getStatusText());
        assertNull(controller.getCurrentTarget());
    }

    private static String write(String name, String content) throws IOException {
        final Path file = tempDir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file.toAbsolutePath().toString().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String provider(String synonym, String path) {
        return "{\"synonym\": \"" + synonym + "\", \"filename\": \"" + path + "\"}";
    }

    private static String box(String... lines) {
        return "\"_woodProviders\": [" + String.join(", ", lines) + "]";
    }

    /**
     * Cross-file link (dep::5 into the shared B tree): the right pane switches its model to
     * B's tree and selects the target; back() restores the previous right-pane model.
     */
    @Test
    public void crossFileLinkSwitchesRightTreeModelAndBackRestores() throws Exception {
        final String b = write("B.json", "{\"shared\": {\"_woodObjectId\": \"5\", \"text\": \"B\"}}");
        final String a = write("A.json", "{" + box(provider("dep", b))
                + ", \"ref\": {\"_woodLink\": \"dep::5\"}}");
        write("P.json", "{" + box(provider("subA", a)) + ", \"anything\": 1}");
        final EditBundle bundle = EditBundle.open(tempDir.resolve("P.json").toFile());

        final JackMasterControl master = new JackMasterControl();
        final EditTree aTree = bundle.findBySynonym("subA");
        final JackEditTreeContainer container = newContainer(master, aTree);
        final DependenciesPaneController controller = container.getDependenciesController();
        controller.setSyncDelayMs(60_000); // deterministic: flush() drives the sync, no EDT timer race
        controller.setBundle(bundle);
        controller.activate();

        final EditNodeAbstract stub = findStub(aTree.getRoot());
        assertNotNull(stub);
        final TreeModel rightModelBefore = container.getRightTree().getTree().getModel();

        select(container.getLeftTree().getTree(), stub);
        controller.flush();

        final EditTree depTree = bundle.findBySynonym("dep");
        assertTrue(container.getRightTree().getTree().getModel() instanceof JackTreeModel);
        assertSame(((JackTreeModel) container.getRightTree().getTree().getModel()).getEditTree(), depTree,
                "cross-file link: the right pane switched to the provider's tree");
        final EditNodeAbstract target = findById(depTree.getRoot(), "5");
        assertSame(selectedNode(container.getRightTree().getTree()), target);
        assertEquals(controller.backStackSize(), 1, "one model on the back stack");

        assertTrue(controller.back(), "back returns to the previous right-pane model");
        assertSame(container.getRightTree().getTree().getModel(), rightModelBefore);
        assertEquals(controller.backStackSize(), 0);
        assertFalse(controller.back(), "back stack empty now");
        bundle.close();
    }

    /**
     * Debounce: with a long delay a selection alone does not sync; flush() forces it. Selecting
     * a non-link node cancels a pending sync.
     */
    @Test
    public void debounceFlushAndCancelSemantics() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree left = importTree("{\"shared\": {\"_woodObjectId\": \"5\"}, \"ref\": {\"_woodLink\": \"this::5\"}}");
        final JackEditTreeContainer container = newContainer(master, left);
        final DependenciesPaneController controller = container.getDependenciesController();
        controller.setSyncDelayMs(60_000);
        controller.activate();

        final EditNodeAbstract stub = findStub(left.getRoot());
        select(container.getLeftTree().getTree(), stub);
        assertNull(controller.getCurrentTarget(), "debounced: no sync without flush");
        controller.flush();
        assertNotNull(controller.getCurrentTarget(), "flush forces the pending sync");

        // selecting a non-link node cancels a pending sync
        controller.setSyncDelayMs(60_000);
        final EditNodeAbstract shared = findById(left.getRoot(), "5");
        select(container.getLeftTree().getTree(), shared);
        assertNull(controller.selectedLinkStub(), "the shared object is not a link stub");
        controller.flush();
        assertNotNull(controller.getCurrentTarget(), "previous target stays - non-link selection does not reset it");
    }

    /**
     * Mode wiring: the link checkbox activates the Dependencies mode only while no diff is
     * open; collapsing the pane deactivates it.
     */
    @Test
    public void linkCheckboxTogglesDependenciesMode() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree left = importTree("{\"a\": 1}");
        final JackEditTreeContainer container = newContainer(master, left);
        final DependenciesPaneController controller = container.getDependenciesController();
        assertFalse(controller.isActive(), "fresh tab: pane collapsed, mode off");

        container.getLeftTree().getLinkCheckBox().doClick();
        assertTrue(controller.isActive(), "link pane visible: Dependencies mode active");

        container.getLeftTree().getLinkCheckBox().doClick();
        assertFalse(controller.isActive(), "pane collapsed again: mode off");
    }
}
