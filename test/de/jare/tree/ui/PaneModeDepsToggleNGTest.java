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
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

/**
 * Tests for the Deps checkbox of the mode toggle row (concept CONCEPT_ObjectPane_WoodLinks.md §11.1):
 * the dependencies mode gets its own explicit toggle - selecting it closes an open model view or diff
 * and expands the right pane; deselecting collapses the pane. The three mode checkboxes (Deps/Diff/Model)
 * are mutually exclusive, the Deps checkbox mirrors the actual pane state.
 *
 * @author Janusch Rentenatus
 */
public class PaneModeDepsToggleNGTest {

    private static EditTree importTree(String json) throws Exception {
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(json, JsonDebugLevel.SIMPLE), "this");
    }

    private static JackEditTreeContainer newContainer(EditTree left) {
        final JackEditTreeContainer container = new JackEditTreeContainer(new JackMasterControl(), "this", "this");
        container.getLeftTree().getTree().setModel(new JackTreeModel(left));
        return container;
    }

    @AfterMethod
    public void clearRemembered() {
        TreeDiffSides.remember(null, null, false);
    }

    /**
     * Fresh tab: pane collapsed, so Deps is NOT checked even though the pane mode reads DEPENDENCIES.
     * Checking Deps expands the right pane and activates the dependencies controller.
     */
    @Test
    public void depsCheckboxExpandsPaneAndActivatesDependencies() throws Exception {
        final JackEditTreeContainer container = newContainer(importTree("{\"a\": 1}"));
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.getDepsCheckBox().isSelected(), "fresh tab: pane collapsed, Deps unchecked");
        assertFalse(container.getDependenciesController().isActive());

        container.getDepsCheckBox().doClick();
        assertTrue(container.getDepsCheckBox().isSelected());
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertTrue(container.getRightTree().isVisible());
        assertTrue(container.getDependenciesController().isActive(), "dependencies mode active");

        container.getDepsCheckBox().doClick();
        assertFalse(container.getDepsCheckBox().isSelected(), "deselecting collapses the pane");
        assertFalse(container.getRightTree().isVisible());
        assertFalse(container.getDependenciesController().isActive());
    }

    /**
     * MODEL and Deps are exclusive: opening the model view unchecks Deps, checking Deps closes the
     * model view again and shows the dependencies view.
     */
    @Test
    public void depsReplacesModelAndModelUnchecksDeps() throws Exception {
        final JackEditTreeContainer container = newContainer(importTree("{\"a\": 1}"));
        container.getDepsCheckBox().doClick();
        assertTrue(container.getDepsCheckBox().isSelected());

        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertFalse(container.getDepsCheckBox().isSelected(), "MODEL open: Deps unchecked");

        container.getDepsCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.isModelOpen(), "model view closed by the Deps toggle");
        assertFalse(container.getModelCheckBox().isSelected());
        assertTrue(container.getDepsCheckBox().isSelected());
        assertTrue(container.getDependenciesController().isActive());
    }

    /**
     * DIFF and Deps are exclusive: opening the diff unchecks Deps, checking Deps closes the diff
     * (the remembered side stays marked, the Diff checkbox can reopen it).
     */
    @Test
    public void depsReplacesDiffAndDiffUnchecksDeps() throws Exception {
        final EditTree left = importTree("{\"a\": 1}");
        final EditTree other = importTree("{\"b\": 2}");
        final JackEditTreeContainer container = newContainer(left);
        TreeDiffSides.remember(other.getRoot(), new JackTreeModel(other), true);

        container.getDepsCheckBox().doClick();
        assertTrue(container.getDepsCheckBox().isSelected());

        container.getDiffCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertTrue(container.getDiffController().isOpen());
        assertFalse(container.getDepsCheckBox().isSelected(), "DIFF open: Deps unchecked");

        container.getDepsCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.getDiffController().isOpen(), "diff closed by the Deps toggle");
        assertFalse(container.getDiffCheckBox().isSelected());
        assertTrue(container.getDepsCheckBox().isSelected());
        assertTrue(container.getDependenciesController().isActive());
        assertTrue(TreeDiffSides.hasRemembered(), "the marked side survives - Diff can reopen");
    }
}
