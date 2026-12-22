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
 * Tests for the Model pane mode's controller (concept docs/concepts/model-view.md section 4):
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
     * Object pane hook (JsonJackObjectPane row click): syncFromObjectPane schedules the row's field
     * property through the same debounced sync as a left-tree click - the field declaration is selected
     * in the right pane. While the mode is inactive the hook is ignored; a null row (header/synthetic)
     * keeps the current right selection.
     */
    @Test(retryAnalyzer = SwingRaceRetryAnalyzer.class)
    public void objectPaneSyncSelectsFieldDeclarationInRightPane() throws Exception {
        final Path descr = tempDir.resolve("metaObjPane.json");
        Files.writeString(descr,
                "{\"describedTypes\": {\"Person\": {\"fields\": {\"name\": {\"type\": \"String\"}}}}}",
                StandardCharsets.UTF_8);
        final EditTree left = importTree("{\"person\": {\"name\": \"Alice\"}}");
        setDescriptionFilePath(left, descr.toString());
        final JackEditTreeContainer container = newContainer(left);
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);

        final EditNodeObject person = findObjectUnder(left.getRoot(), "person");
        assertNotNull(person);
        person.setJsonType(new JsonTypeDescriptor("Person"));
        final EditNodeProperty nameProp = (EditNodeProperty) findChild(left.getRoot(), "name");
        nameProp.setJsonField(new JsonFieldDescriptor("name", "String"));

        // inactive mode: the hook is ignored
        controller.syncFromObjectPane(nameProp);
        flushAndSettle(controller);
        assertNull(controller.getCurrentLeft(), "inactive mode ignores the object pane hook");

        container.getModelCheckBox().doClick();
        assertNotNull(controller.getModelTree());

        controller.syncFromObjectPane(nameProp);
        flushAndSettle(controller);
        final EditNodeAbstract sel = selectedNode(container.getRightTree().getTree());
        assertNotNull(sel, "the object pane row selects a declaration in the right pane");
        assertEquals(sel.getName(), "name");
        assertSame(controller.getCurrentDecl(), sel);
        assertSame(controller.getCurrentLeft(), nameProp);

        // null row (jsonType header / synthetic row): ignored, right selection kept
        controller.syncFromObjectPane(null);
        flushAndSettle(controller);
        assertSame(selectedNode(container.getRightTree().getTree()), sel,
                "a null property keeps the right selection");
    }

    /**
     * Mode switched on with a node already selected: activate() must schedule the current selection
     * itself (an unchanged selection fires no event, so no listener callback comes) - the right pane
     * syncs and the overlay line is drawn without a second click.
     */
    @Test
    public void activateWithAlreadySelectedNodeSyncsRightPane() throws Exception {
        final Path descr = tempDir.resolve("meta3b.json");
        Files.writeString(descr,
                "{\"describedTypes\": {\"Person\": {\"fields\": {\"name\": {\"type\": \"String\"}}}}}",
                StandardCharsets.UTF_8);
        final EditTree left = importTree("{\"person\": {\"name\": \"Alice\"}}");
        setDescriptionFilePath(left, descr.toString());
        final JackEditTreeContainer container = newContainer(left);
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);

        final EditNodeObject person = findObjectUnder(left.getRoot(), "person");
        assertNotNull(person);
        person.setJsonType(new JsonTypeDescriptor("Person"));

        // select FIRST, activate AFTER - the "model checkbox on with node selected" scenario
        select(container.getLeftTree().getTree(), person);
        container.getModelCheckBox().doClick();
        flushAndSettle(controller);
        controller.flush(); // the invokeLater-scheduled sync may have landed during the settle

        assertSame(controller.getCurrentLeft(), person,
                "activate() scheduled the already selected node via invokeLater");
        assertNotNull(controller.getCurrentDecl(), "declaration resolved without a second click");
        assertEquals(selectedNode(container.getRightTree().getTree()).getName(), "Person",
                "the right pane selects the declaration immediately");
    }

    /**
     * Real-world model shape: "fields" is an ARRAY of descriptor objects, so no model-tree node is
     * named after the field - the entry object carrying the child property fieldName=<name> is the
     * declaration. Field sync left->right must find it (regression: fields never synced).
     */
    @Test
    public void fieldDeclarationSyncsWhenFieldsAreAnArray() throws Exception {
        final Path dir = tempDir.resolve("fieldarray");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("model.json"),
                "{\"modelName\": \"M\", \"rootNodeCast\": \"Person\", \"describedTypes\": {\"Person\": {\"typeName\": \"Person\", "
                + "\"nodeType\": \"OBJECT\", \"primitive\": false, \"reflective\": false, "
                + "\"fields\": [{\"fieldName\": \"name\", \"typeName\": \"String\", \"collectionType\": \"none\", "
                + "\"required\": false, \"constructorParam\": false, \"getter\": \"getName\", \"setter\": \"setName\"}]}}}",
                StandardCharsets.UTF_8);
        final Path config = dir.resolve("config.json");
        Files.writeString(config,
                "{\"_woodModel\": {\"fileName\": \"" + dir.resolve("model.json").toAbsolutePath().toString().replace("\\", "\\\\") + "\"}, \"person\": {\"name\": \"Alice\"}}",
                StandardCharsets.UTF_8);
        final EditTree left = JsonTreeConverter.fromJsonFile(config.toFile());
        Thread.sleep(800); // let the soft parser assign types/fields
        final JackEditTreeContainer container = newContainer(left);
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);
        container.getModelCheckBox().doClick();
        assertNotNull(controller.getModelTree());

        final EditNodeAbstract nameProp = findChild(left.getRoot(), "name");
        assertNotNull(nameProp, "field node in the left tree");
        select(container.getLeftTree().getTree(), nameProp);
        flushAndSettle(controller);
        controller.flush();

        assertNotNull(controller.getCurrentDecl(), "field declaration found although fields is an array");
        assertSame(selectedNode(container.getRightTree().getTree()), controller.getCurrentDecl(),
                "the right pane selects the field declaration");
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
    /**
     * Right->left via a clicked MAP KEY: the key property of describedTypes is clicked - its VALUE
     * (the type descriptor object) is what maps, matched through the descriptor-level reverse
     * index. No node-name string compare anywhere.
     */
    @Test
    public void rightMapKeySelectsValueInstancesLeft() throws Exception {
        final Path dir = tempDir.resolve("mapkey");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("model.json"),
                "{\"modelName\": \"M\", \"rootNodeCast\": \"Root\", \"describedTypes\": {"
                + "\"Root\": {\"typeName\": \"Root\", \"nodeType\": \"OBJECT\", \"primitive\": false, \"reflective\": false, "
                + "\"fields\": [{\"fieldName\": \"friends\", \"typeName\": \"Person\", \"collectionType\": \"list\", "
                + "\"required\": false, \"constructorParam\": false, \"getter\": \"getFriends\", \"setter\": \"setFriends\"}]}, "
                + "\"Person\": {\"typeName\": \"Person\", \"nodeType\": \"OBJECT\", \"primitive\": false, \"reflective\": false, "
                + "\"fields\": [{\"fieldName\": \"name\", \"typeName\": \"String\", \"collectionType\": \"none\", "
                + "\"required\": false, \"constructorParam\": false, \"getter\": \"getName\", \"setter\": \"setName\"}]}}}",
                StandardCharsets.UTF_8);
        final Path config = dir.resolve("config.json");
        Files.writeString(config,
                "{\"_woodModel\": {\"fileName\": \"" + dir.resolve("model.json").toAbsolutePath().toString().replace("\\", "\\\\") + "\"}, "
                + "\"friends\": [{\"name\": \"Alice\"}, {\"name\": \"Bob\"}]}",
                StandardCharsets.UTF_8);
        final EditTree left = JsonTreeConverter.fromJsonFile(config.toFile());
        Thread.sleep(800); // soft parser assigns types/fields
        final JackEditTreeContainer container = newContainer(left);
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);
        container.getModelCheckBox().doClick();
        assertNotNull(controller.getModelTree());

        // click the MAP KEY property "Person" in describedTypes (not the value object)
        final EditNodeAbstract keyProp = findChild(controller.getModelTree().getRoot(), "Person");
        assertNotNull(keyProp, "the describedTypes map key");
        select(container.getRightTree().getTree(), keyProp);
        controller.syncRightNow();

        assertEquals(controller.getCurrentLefts().size(), 2,
                "the key's value mapped to both Person instances on the left");
        assertNotNull(controller.getCurrentDecl());
    }

    /**
     * Right->left on a node that is NOT a type/field declaration (here: the "modelName" scalar
     * property): nothing maps, the left selection stays - and never via a name string fallback.
     */
    @Test
    public void rightNonDeclarationNodeKeepsLeftSelection() throws Exception {
        final Path dir = tempDir.resolve("nondecl");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("model.json"),
                "{\"modelName\": \"M\", \"rootNodeCast\": \"Person\", \"describedTypes\": {\"Person\": {\"typeName\": \"Person\", "
                + "\"nodeType\": \"OBJECT\", \"primitive\": false, \"reflective\": false, "
                + "\"fields\": [{\"fieldName\": \"name\", \"typeName\": \"String\", \"collectionType\": \"none\", "
                + "\"required\": false, \"constructorParam\": false, \"getter\": \"getName\", \"setter\": \"setName\"}]}}}",
                StandardCharsets.UTF_8);
        final Path config = dir.resolve("config.json");
        Files.writeString(config,
                "{\"_woodModel\": {\"fileName\": \"" + dir.resolve("model.json").toAbsolutePath().toString().replace("\\", "\\\\") + "\"}, "
                + "\"a\": {\"name\": \"Alice\"}}",
                StandardCharsets.UTF_8);
        final EditTree left = JsonTreeConverter.fromJsonFile(config.toFile());
        Thread.sleep(800);
        final JackEditTreeContainer container = newContainer(left);
        final ModelViewController controller = container.getModelController();
        controller.setSyncDelayMs(0);
        container.getModelCheckBox().doClick();
        assertNotNull(controller.getModelTree());

        // select something on the left first
        final EditNodeAbstract a = findObjectUnder(left.getRoot(), "a");
        assertNotNull(a);
        select(container.getLeftTree().getTree(), a);
        flushAndSettle(controller);
        controller.flush();

        // click "modelName" on the right - a scalar, not a declaration
        final EditNodeAbstract modelName = findChild(controller.getModelTree().getRoot(), "modelName");
        assertNotNull(modelName);
        select(container.getRightTree().getTree(), modelName);
        controller.syncRightNow();

        assertSame(selectedNode(container.getLeftTree().getTree()), a,
                "a non-declaration node on the right does not touch the left selection");
    }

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
        assertEquals(controller.instancesOfType("Person").size(), 2);
        assertEquals(controller.instancesOfField("Person#name").size(), 2);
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

    /**
     * C5 four-repo shape (jc package-tree.md §3.6): a description file with {@code classesRepo} /
     * {@code enumsRepo} trees (no legacy {@code rootRepo}) opens in the model view and the type index
     * finds the type declarations inside the repo {@code contents} lists — the model view is the
     * descriptor file's own EditTree, so the four level repos show as trees directly.
     */
    @Test
    public void modelViewIndexesTypesFromFourRepoTrees() throws Exception {
        final Path dir = tempDir.resolve("c5model");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("modelDesc.json"),
                "{\"_woodObjectId\":1, \"modelName\":\"M\","
                        + "\"classesRepo\":{\"repoName\":\"de.jare.demo\",\"contents\":["
                        + "{\"typeName\":\"A\",\"fields\":[]}],\"subRepos\":[]},"
                        + "\"enumsRepo\":{\"repoName\":\"de.jare.demo.def\",\"contents\":["
                        + "{\"typeName\":\"Kind\",\"permittedValues\":{\"X\":\"X\"}}],\"subRepos\":[]},"
                        + "\"interfacesRepo\":null, \"strategiesRepo\":null, \"describedTypes\":{}}",
                StandardCharsets.UTF_8);
        final Path origin = dir.resolve("config.json");
        Files.writeString(origin, "{\"a\": 1}", StandardCharsets.UTF_8);

        final EditTree left = importTree("{\"a\": 1}");
        setDescriptionFilePath(left, "modelDesc.json");
        setOriginFile(left, origin.toString());
        final JackEditTreeContainer container = newContainer(left);
        container.getModelCheckBox().doClick();

        final ModelViewController controller = container.getModelController();
        assertNotNull(controller.getModelTree(), "model tree opened from the C5 file");
        assertEquals(controller.getModelFileName(), "modelDesc.json");

        final java.lang.reflect.Field f = ModelViewController.class.getDeclaredField("typeIndex");
        f.setAccessible(true);
        @SuppressWarnings("unchecked")
        final java.util.Map<String, ?> typeIndex = (java.util.Map<String, ?>) f.get(controller);
        assertTrue(typeIndex.containsKey("A"), "class leaf from classesRepo indexed: " + typeIndex.keySet());
        assertTrue(typeIndex.containsKey("Kind"), "enum leaf from enumsRepo indexed: " + typeIndex.keySet());
    }
}
