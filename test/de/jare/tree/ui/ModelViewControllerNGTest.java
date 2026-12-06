/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.model.JackTreeModel;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import static org.testng.Assert.*;

/**
 * Tests for the Model pane mode's controller (concept docs/koncepts/CONCEPT_ModelView.md section 4):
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
            try (var stream = Files.list(tempDir)) {
                for (Path child : stream.toList()) {
                    Files.deleteIfExists(child);
                }
            }
            Files.deleteIfExists(tempDir);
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

    @Test
    public void modelLoadsDescriptionIntoRightPaneReadonly() throws Exception {
        final Path descr = tempDir.resolve("model.json");
        Files.writeString(descr, "{\"types\": {\"name\": {\"_class\": \"JsonTypeDescriptor\"}}}",
                StandardCharsets.UTF_8);
        final EditTree left = importTree("{\"a\": 1}");
        setDescriptionFilePath(left, descr.toString());
        final JackEditTreeContainer container = newContainer(left);

        container.getLeftTree().getModelCheckBox().doClick();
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
        container.getLeftTree().getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertNull(container.getModelController().getModelTree());
        assertTrue(container.getModelBannerLabel().getText().contains("keine Description"));
    }
}
