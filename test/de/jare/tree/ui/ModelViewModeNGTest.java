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
import de.jare.tree.ui.DiffViewController;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import static org.testng.Assert.*;

/**
 * Mode tests for the Model view of the right pane (concept docs/concepts/CONCEPT_ModelView.md
 * section 3): the Model checkbox opens MODEL (banner on, right pane visible, Dependencies paused),
 * closing restores the last mode, MODEL and DIFF are mutually exclusive, and after MODEL closed
 * with lastMode=DIFF the marked diff pair reopens (back to diffing).
 *
 * @author Janusch Rentenatus
 */
public class ModelViewModeNGTest {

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

    @Test
    public void modelCheckboxOpensAndClosesModelMode() throws Exception {
        final JackEditTreeContainer container = newContainer(importTree("{\"a\": 1}"));
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.isModelOpen());

        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertTrue(container.isModelOpen());
        assertTrue(container.getRightTree().isVisible());
        assertTrue(container.getModelBanner().isVisible());
        assertTrue(container.getModelCheckBox().isSelected());
        assertTrue(container.getModelCheckBox().isSelected());
        // dependencies mode pauses while MODEL is open
        assertFalse(container.getDependenciesController().isActive());

        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.getModelBanner().isVisible());
        assertTrue(container.getDependenciesController().isActive());
    }

    @Test
    public void enteringDiffUnchecksModelAndDepsCheckboxes() throws Exception {
        final EditTree left = importTree("{\"a\": 1}");
        final EditTree other = importTree("{\"b\": 2}");
        final JackEditTreeContainer container = newContainer(left);
        TreeDiffSides.remember(other.getRoot(), new JackTreeModel(other), true);

        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertTrue(container.getModelCheckBox().isSelected());

        container.getDiffCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertTrue(container.getDiffCheckBox().isSelected());
        assertFalse(container.getModelCheckBox().isSelected(), "model checkbox must be unchecked in diff mode");
        assertFalse(container.getDepsCheckBox().isSelected(), "deps checkbox must be unchecked in diff mode");
    }

    @Test
    public void openingDiffViaControllerUnchecksModelAndDeps() throws Exception {
        final EditTree left = importTree("{\"a\": 1}");
        final EditTree other = importTree("{\"b\": 2}");
        final JackEditTreeContainer container = newContainer(left);
        TreeDiffSides.remember(other.getRoot(), new JackTreeModel(other), true);

        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);

        // the popup path: the diff opens via the controller while the model view is open
        container.getDiffController().open(left, other.getRoot(), DiffViewController.Kind.W2);
        assertTrue(container.getDiffController().isOpen());
        assertFalse(container.isModelOpen(), "diff replaces the model view");
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertFalse(container.getModelCheckBox().isSelected(), "model checkbox unchecked in diff mode");
        assertFalse(container.getDepsCheckBox().isSelected(), "deps checkbox unchecked in diff mode");
        assertTrue(container.getDiffCheckBox().isSelected(), "diff checkbox checked while diff is open");
    }

    @Test
    public void modelAndDiffAreExclusiveAndDiffReopensAfterModel() throws Exception {
        final EditTree left = importTree("{\"a\": 1}");
        final EditTree other = importTree("{\"b\": 2}");
        final JackEditTreeContainer container = newContainer(left);
        TreeDiffSides.remember(other.getRoot(), new JackTreeModel(other), true);

        // open the diff first
        container.getDiffCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertTrue(container.getDiffController().isOpen());

        // MODEL replaces DIFF
        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertFalse(container.getDiffController().isOpen());

        // closing MODEL restores the last mode (DIFF): the marked pair reopens
        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertTrue(container.getDiffController().isOpen());

        // and DIFF replaces MODEL again
        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        container.getDiffCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertFalse(container.isModelOpen());
        assertFalse(container.getModelBanner().isVisible());
    }

    @Test
    public void modelCheckboxClosesBackToDependencies() throws Exception {
        final JackEditTreeContainer container = newContainer(importTree("{\"a\": 1}"));
        container.getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);

        // the Model checkbox closes the model view again -> dependencies (no diff was open)
        container.getModelCheckBox().doClick();
        assertFalse(container.getModelCheckBox().isSelected());
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.getModelBanner().isVisible());
        assertTrue(container.getDependenciesController().isActive());
    }
}
