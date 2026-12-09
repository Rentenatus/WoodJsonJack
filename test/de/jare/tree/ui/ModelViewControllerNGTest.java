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
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor;
import de.jare.jsoncasted.model.descriptor.JsonTypeDescriptor;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.model.JackTreeModel;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import static org.testng.Assert.*;

/**
 * Tests for the Model pane mode's controller (concept docs/concepts/CONCEPT_ModelView.md section 4):
 * activating MODEL loads the left tree's description file into the right pane (read-only, banner names
 * the file), the cache reuses an unchanged file and reloads after an edit, and a left tree without a
 * description path shows a hint instead of a model.
 *
 * @author Janusch Rentenatus
 */
public class ModelViewControllerNGTest {

    private static Path tempDir;

    @BeforeClass
    public static void createTempDir() throws Exception {
        tempDir = Files.createTempDirectory("model-view");
    }

    @AfterClass
    public static void removeTempDir() throws Exception {
        if (tempDir != null) {
            try (var walk = Files.walk(tempDir)) {
                for (Path child : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    private static EditTree importTree(String json) throws Exception {
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(json, JsonDebugLevel.SIMPLE), "this");
    }

    private static JackEditTreeContainer newContainer(EditTree left) {
        final JackEditTreeContainer container = new JackEditTreeContainer(new JackMasterControl(), "this", "this");
        container.getLeftTree().getTree().setModel(new JackTreeModel(left));
        return container;
    }

    private static void setDescriptionFilePath(EditTree tree, String path) throws Exception {
        final Method m = EditTree.class.getDeclaredMethod("setDescriptionFilePath", String.class);
        m.setAccessible(true);
        m.invoke(tree, path);
    }

    private static void setOriginFile(EditTree tree, String path) throws Exception {
        final java.lang.reflect.Field f = EditTree.class.getDeclaredField("originFile");
        f.setAccessible(true);
        f.set(tree, path);
    }

    /**
     * A relative _woodModel path must resolve against the origin file's directory, not the CWD
     * (regression: FileNotFoundException _____configDesc.json when the CWD differs).
     */
    @Test
    public void relativeDescriptionPathResolvesAgainstOriginFile() throws Exception {
        final Path dir = tempDir.resolve("proj");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("_____configDesc.json"),
                "{\"describedTypes\": {\"Person\": {}}}", StandardCharsets.UTF_8);
        final Path origin = dir.resolve("config.json");
        Files.writeString(origin, "{\"a\": 1}", StandardCharsets.UTF_8);

        final EditTree left = importTree("{\"a\": 1}");
        setDescriptionFilePath(left, "_____configDesc.json"); // raw relative path, like _woodModel carries it
        setOriginFile(left, origin.toString());
        final JackEditTreeContainer container = newContainer(left);
        container.getModelCheckBox().doClick();

        final ModelViewController controller = container.getModelController();
        assertNotNull(controller.getModelTree());
        assertEquals(controller.getModelFileName(), "_____configDesc.json");
        assertTrue(container.getModelBannerLabel().getText().contains("_____configDesc.json"));
    }

    /**
     * Bundle lane without own file: a sub-resource tab carries no _woodModel of its own - the model
     * view falls back to the bundle main tree's description (resolved against the main origin file).
     */
    @Test
    public void bundleTabWithoutOwnModelFileFallsBackToBundleMainDescription() throws Exception {
        final Path dir = tempDir.resolve("bundle");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("modelDesc.json"),
                "{\"_woodObjectId\":1, \"modelName\":\"M\", \"describedTypes\":{\"Person\":{\"typeName\":\"Person\",\"fields\":[]}}}",
                StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("sub.json"), "{\"a\": 1}", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("main.json"),
                "{\"_woodModel\":{\"fileName\":\"modelDesc.json\"},"
                        + "\"_woodProviders\":[{\"synonym\":\"model\",\"filename\":\"modelDesc.json\"},"
                        + "{\"synonym\":\"sub\",\"filename\":\"sub.json\"}]}",
                StandardCharsets.UTF_8);
        final EditBundle bundle = EditBundle.open(dir.resolve("main.json").toFile());
        try {
            final EditTree sub = bundle.findBySynonym("sub");
            assertNotNull(sub);
            assertNull(sub.getDescriptionFilePath(), "sub tab carries no own _woodModel file");
            assertEquals(bundle.getMainTree().getDescriptionFilePath(), "modelDesc.json");

            final JackEditTreeContainer container = newContainer(sub);
            final ModelViewController controller = container.getModelController();
            controller.setBundle(bundle);
            container.getModelCheckBox().doClick();

            assertNotNull(controller.getModelTree());
            assertEquals(controller.getModelFileName(), "modelDesc.json");
            assertTrue(container.getModelBannerLabel().getText().contains("modelDesc.json"));
        } finally {
            bundle.close();
        }
    }

    /**
     * Bundle model tab (a description opened as sub resource): the meta descriptor is adopted and
     * the description file path is null - the model view shows the file-less meta-model serialized
     * in memory instead of opening a description file.
     */
    @Test
    public void bundleModelTabShowsFileLessMetaModel() throws Exception {

        final Path dir = tempDir.resolve("bundlemeta");
        Files.createDirectories(dir);

        Files.writeString(dir.resolve("modelDesc.json"),
                "{\"_woodObjectId\":1, \"modelName\":\"M\", \"describedTypes\":{\"Person\":{\"typeName\":\"Person\",\"fields\":[]}}}",
                StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("main.json"),
                "{\"_woodModel\":{\"fileName\":\"modelDesc.json\"},"
                        + "\"_woodProviders\":[{\"synonym\":\"model\",\"filename\":\"modelDesc.json\"}]}",
                StandardCharsets.UTF_8);
        final EditBundle bundle = EditBundle.open(dir.resolve("main.json").toFile());
        try {

            final EditTree modelTab = bundle.findBySynonym("model");
            assertNotNull(modelTab);
            assertNull(modelTab.getDescriptionFilePath(), "model tab is file-less (meta adopted)");
            assertNotNull(modelTab.getJsonModelDescriptor(), "meta descriptor adopted from describedTypes");

            final JackEditTreeContainer container = newContainer(modelTab);
            final ModelViewController controller = container.getModelController();
            controller.setBundle(bundle);

            container.getModelCheckBox().doClick();

            assertTrue(controller.isActive());
            assertNotNull(controller.getModelTree());
            assertEquals(controller.getModelFileName(), "meta-model (in-memory)");
            assertTrue(container.getModelBannerLabel().getText().contains("meta-model"));
        } finally {
            bundle.close();
        }
    }

    /**
     * The bundle document tab (.woodbundle.json as origin file, no own description path): the model
     * view shows the model of the bundle STRUCTURE itself (in-memory bundle model from
     * WoodProjectDefinition) - not the bundle main's description (regression: the fallback to the
     * main's model showed the wrong model).
     */
    @Test
    public void bundleDocumentTabShowsBundleStructureModelNotMainModel() throws Exception {
        final Path dir = tempDir.resolve("zzz-doc");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("modelDesc.json"),
                "{\"_woodObjectId\":1, \"modelName\":\"M\", \"describedTypes\":{\"Person\":{\"typeName\":\"Person\",\"fields\":[]}}}",
                StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("main.json"),
                "{\"_woodModel\":{\"fileName\":\"modelDesc.json\"}}", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(".woodbundle.json"),
                "{\"name\":\"b\",\"main\":\"main.json\",\"files\":[\"main.json\"]}", StandardCharsets.UTF_8);
        final EditBundle bundle = EditBundle.open(dir.resolve("main.json").toFile());
        try {
            final EditTree left = importTree("{\"name\":\"b\"}");
            setOriginFile(left, dir.resolve(".woodbundle.json").toString());
            assertNull(left.getDescriptionFilePath());

            final JackEditTreeContainer container = newContainer(left);
            final ModelViewController controller = container.getModelController();
            controller.setBundle(bundle);
            container.getModelCheckBox().doClick();

            assertNotNull(controller.getModelTree());
            assertEquals(controller.getModelFileName(), "bundle-model (in-memory)",
                    "the bundle document shows the bundle structure model, not the main's modelDesc.json");
            assertTrue(container.getModelBannerLabel().getText().contains("bundle-model"));
            assertTrue(controller.getModelTree().getRoot().getChildCount() > 0,
                    "the generated bundle model expands below the root (describe(), no disk file)");
        } finally {
            bundle.close();
        }
    }

    @Test
    public void modelLoadsDescriptionIntoRightPaneReadonly() throws Exception {
        final Path descr = tempDir.resolve("model.json");
        Files.writeString(descr, "{\"types\": {\"name\": {\"_class\": \"JsonTypeDescriptor\"}}}",
                StandardCharsets.UTF_8);
        final EditTree left = importTree("{\"a\": 1}");
        setDescriptionFilePath(left, descr.toString());
        final JackEditTreeContainer container = newContainer(left);

        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);

        final ModelViewController controller = container.getModelController();
        assertTrue(controller.isActive());
        assertNotNull(controller.getModelTree());
        assertEquals(controller.getModelFileName(), "model.json");
        // right pane shows the model tree, read-only
        final JackTreeModel rightModel = (JackTreeModel) container.getRightTree().getTree().getModel();
        assertSame(rightModel.getEditTree(), controller.getModelTree());
        assertTrue(container.getRightTree().isReadonly());
        assertTrue(container.getModelBannerLabel().getText().contains("model.json"));
    }

    @Test
    public void cacheReusesUnchangedFileAndReloadsAfterEdit() throws Exception {
        final Path descr = tempDir.resolve("cached.json");
        Files.writeString(descr, "{\"a\": 1}", StandardCharsets.UTF_8);
        final JackEditTreeContainer container = newContainer(importTree("{\"x\": 0}"));
        final ModelViewController controller = container.getModelController();

        assertTrue(controller.openModel(descr.toFile()));
        final EditTree first = controller.getModelTree();
        assertNotNull(first);

        // unchanged file (same mtime+size): cache hit, same instance, no rebuild of the right pane
        assertTrue(controller.openModel(descr.toFile()));
        assertSame(controller.getModelTree(), first);

        // edited file (different size): reload, new instance
        Files.writeString(descr, "{\"a\": 1, \"b\": 2}", StandardCharsets.UTF_8);
        assertTrue(controller.openModel(descr.toFile()));
        assertNotSame(controller.getModelTree(), first);
    }

    @Test
    public void modelWithoutDescriptionShowsHint() throws Exception {
        final JackEditTreeContainer container = newContainer(importTree("{\"a\": 1}"));
        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertNull(container.getModelController().getModelTree());
        assertTrue(container.getModelBannerLabel().getText().contains("keine Description"));
    }

    /** Finds the EditNodeObject that sits under the property with the given name. */
    private static EditNodeObject findObjectUnder(EditNodeAbstract node, String propName) {
        for (int i = 0; i < node.getChildCount(); i++) {
            final EditNodeAbstract child = node.getChildAt(i);
            if (child instanceof EditNodeProperty p && propName.equals(p.getName())) {
                for (int j = 0; j < p.getChildCount(); j++) {
                    if (p.getChildAt(j) instanceof EditNodeObject o) {
                        return o;
                    }
                }
            }
            final EditNodeObject hit = findObjectUnder(child, propName);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static EditNodeAbstract findChild(EditNodeAbstract node, String name) {
        if (name.equals(node.getName())) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            final EditNodeAbstract hit = findChild(node.getChildAt(i), name);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static void select(JTree tree, EditNodeAbstract node) {
        final JackTreeModel model = (JackTreeModel) tree.getModel();
        final DefaultMutableTreeNode sw = model.findNodeByIdAndRange(
                node.getEditId(), node.getLeftRange(), node.getTimesRange());
        assertNotNull(sw, "swing node of " + node.getName());
        tree.setSelectionPath(new TreePath(sw.getPath()));
    }

    /** Bounded wait for the left pane selection (the debounce timer fires on the EDT). */
    private static TreePath[] waitForLeftSelection(JackEditTreeContainer container, int expected)
            throws Exception {
        TreePath[] paths = null;
        for (int i = 0; i < 40; i++) {
            paths = container.getLeftTree().getTree().getSelectionPaths();
            if (paths != null && paths.length == expected) {
                return paths;
            }
            Thread.sleep(50);
        }
        return paths;
    }

    /**
     * Flushes the controller's pending sync and then settles the EDT for 60 ms, so the right pane
     * selection is really applied before the assertions read it (the selection sync runs on the
     * EDT - without the settle the test races the event queue).
     */
    private static void flushAndSettle(ModelViewController controller) throws InterruptedException {
        controller.flush();
        Thread.sleep(60);
    }

    private static EditNodeAbstract selectedNode(JTree tree) {
        final TreePath[] paths = tree.getSelectionPaths();
        if (paths == null || paths.length == 0) {
            return null;
        }
        return (EditNodeAbstract) ((DefaultMutableTreeNode) paths[0].getLastPathComponent()).getUserObject();
    }

    /**
     * Left click on an object with a resolved type selects the type declaration in the model tree
     * (right pane); a click on a property with a resolved field selects the field declaration under
     * the parent type's node (concept section 5).
     */
    @Test(retryAnalyzer = SwingRaceRetryAnalyzer.class)
    public void selectionSyncsDeclarationIntoRightPane() throws Exception {
        final Path descr = tempDir.resolve("meta.json");
        Files.writeString(descr,
                "{\"describedTypes\": {\"Person\": {\"fields\": {\"name\": {\"type\": \"String\"}}}}}",
                StandardCharsets.UTF_8);
        final EditTree left = importTree("{\"person\": {\"name\": \"Alice\"}}");
        setDescriptionFilePath(left, descr.toString());
        final JackEditTreeContainer container = newContainer(left);
        container.getModelCheckBox().doClick();
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);
        assertNotNull(controller.getModelTree());

        final EditNodeObject person = findObjectUnder(left.getRoot(), "person");
        assertNotNull(person);
        person.setJsonType(new JsonTypeDescriptor("Person"));
        final EditNodeProperty nameProp = (EditNodeProperty) findChild(left.getRoot(), "name");
        nameProp.setJsonField(new JsonFieldDescriptor("name", "String"));

        // object click -> type declaration "Person" in the right pane
        select(container.getLeftTree().getTree(), person);
        flushAndSettle(controller);
        assertEquals(selectedNode(container.getRightTree().getTree()).getName(), "Person");
        // the soft glass-pane line runs from the left instance node to the right declaration
        assertSame(controller.getCurrentLeft(), person);
        assertEquals(controller.getCurrentDecl().getName(), "Person");

        // property click -> field declaration "name" under the Person type node
        select(container.getLeftTree().getTree(), nameProp);
        flushAndSettle(controller);
        final EditNodeAbstract sel = selectedNode(container.getRightTree().getTree());
        assertEquals(sel.getName(), "name");
    }

    /**
     * A node without a resolved type/field (here: the root) does not change the right pane selection.
     */
    @Test
    public void nodeWithoutTypeKeepsRightSelection() throws Exception {
        final Path descr = tempDir.resolve("meta2.json");
        Files.writeString(descr, "{\"describedTypes\": {\"Person\": {}}}", StandardCharsets.UTF_8);
        final EditTree left = importTree("{\"person\": {\"name\": \"Alice\"}}");
        setDescriptionFilePath(left, descr.toString());
        final JackEditTreeContainer container = newContainer(left);
        container.getModelCheckBox().doClick();
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);

        final EditNodeObject person = findObjectUnder(left.getRoot(), "person");
        assertNotNull(person);
        person.setJsonType(new JsonTypeDescriptor("Person"));
        select(container.getLeftTree().getTree(), person);
        flushAndSettle(controller);
        assertEquals(selectedNode(container.getRightTree().getTree()).getName(), "Person");

        select(container.getLeftTree().getTree(), left.getRoot());
        flushAndSettle(controller);
        assertEquals(selectedNode(container.getRightTree().getTree()).getName(), "Person");
    }

    /**
     * Phase 2 (concept section 7): selecting a declaration in the model tree (right pane) highlights
     * all matching instances in the left pane - the type declaration selects all objects of that
     * type, the field declaration selects all properties with that field.
     */
    @Test
    public void rightClickHighlightsAllInstancesLeft() throws Exception {
        final Path descr = tempDir.resolve("meta3.json");
        Files.writeString(descr,
                "{\"describedTypes\": {\"Person\": {\"fields\": {\"name\": {\"type\": \"String\"}}}}}",
                StandardCharsets.UTF_8);
        final EditTree left = importTree("{\"a\": {\"name\": \"Alice\"}, \"b\": {\"name\": \"Bob\"}}");
        setDescriptionFilePath(left, descr.toString());
        final JackEditTreeContainer container = newContainer(left);
        container.getModelCheckBox().doClick();
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);
        assertNotNull(controller.getModelTree());
        final EditNodeObject objA = findObjectUnder(left.getRoot(), "a");
        final EditNodeObject objB = findObjectUnder(left.getRoot(), "b");
        objA.setJsonType(new JsonTypeDescriptor("Person"));
        objB.setJsonType(new JsonTypeDescriptor("Person"));
        ((EditNodeProperty) findChild(objA, "name")).setJsonField(new JsonFieldDescriptor("name", "String"));
        ((EditNodeProperty) findChild(objB, "name")).setJsonField(new JsonFieldDescriptor("name", "String"));
        assertEquals(controller.instancesOf("Person").size(), 2);
        assertEquals(controller.instancesOf("name").size(), 2);
        select(container.getRightTree().getTree(),
                findChild(controller.getModelTree().getRoot(), "Person"));
        controller.syncRightNow();
        TreePath[] paths = waitForLeftSelection(container, 2);
        assertEquals(paths.length, 2);
        assertEquals(controller.getCurrentLeft().getName(), "Object");
        assertEquals(controller.getCurrentDecl().getName(), "Person");
        assertEquals(controller.getCurrentLefts().size(), 2);
        final javax.swing.JTree leftTree = container.getLeftTree().getTree();
        final javax.swing.JTree rightTree = container.getRightTree().getTree();
        leftTree.setSize(400, 800);
        rightTree.setSize(400, 800);
        for (int i = 0; i < leftTree.getRowCount(); i++) {
            leftTree.expandRow(i);
        }
        for (int i = 0; i < rightTree.getRowCount(); i++) {
            rightTree.expandRow(i);
        }
        final java.util.List<java.awt.Rectangle[]> pairs = controller.modelLinePairs(leftTree);
        assertNotNull(pairs);
        assertEquals(pairs.size(), 2);
        select(container.getRightTree().getTree(),
                findChild(controller.getModelTree().getRoot(), "name"));
        controller.syncRightNow();
        paths = waitForLeftSelection(container, 2);
        assertEquals(paths.length, 2);
        assertEquals(controller.getCurrentLefts().size(), 2);
        for (TreePath p : paths) {
            assertEquals(((EditNodeAbstract) ((DefaultMutableTreeNode) p.getLastPathComponent())
                    .getUserObject()).getName(), "name");
        }
    }
}
