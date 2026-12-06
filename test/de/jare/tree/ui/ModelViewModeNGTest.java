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
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import static org.testng.Assert.*;

/**
 * Mode tests for the Model view of the right pane (concept docs/koncepts/CONCEPT_ModelView.md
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

        container.getLeftTree().getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertTrue(container.isModelOpen());
        assertTrue(container.getRightTree().isVisible());
        assertTrue(container.getModelBanner().isVisible());
        assertTrue(container.getLeftTree().getModelCheckBox().isSelected());
        assertTrue(container.getRightTree().getModelCheckBox().isSelected());
        // dependencies mode pauses while MODEL is open
        assertFalse(container.getDependenciesController().isActive());

        container.getLeftTree().getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.getModelBanner().isVisible());
        assertTrue(container.getDependenciesController().isActive());
    }

    @Test
    public void modelAndDiffAreExclusiveAndDiffReopensAfterModel() throws Exception {
        final EditTree left = importTree("{\"a\": 1}");
        final EditTree other = importTree("{\"b\": 2}");
        final JackEditTreeContainer container = newContainer(left);
        TreeDiffSides.remember(other.getRoot(), new JackTreeModel(other), true);

        // open the diff first
        container.getLeftTree().getDiffCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertTrue(container.getDiffController().isOpen());

        // MODEL replaces DIFF
        container.getLeftTree().getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        assertFalse(container.getDiffController().isOpen());

        // closing MODEL restores the last mode (DIFF): the marked pair reopens
        container.getLeftTree().getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertTrue(container.getDiffController().isOpen());

        // and DIFF replaces MODEL again
        container.getLeftTree().getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);
        container.getLeftTree().getDiffCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.DIFF);
        assertFalse(container.isModelOpen());
        assertFalse(container.getModelBanner().isVisible());
    }

    @Test
    public void bannerCloseButtonReturnsToDependencies() throws Exception {
        final JackEditTreeContainer container = newContainer(importTree("{\"a\": 1}"));
        container.getLeftTree().getModelCheckBox().doClick();
        assertEquals(container.getPaneMode(), PaneMode.MODEL);

        // the banner's x closes the model view -> dependencies (no diff was open)
        container.getModelBannerCloseButtonForTest().doClick();
        assertFalse(container.getLeftTree().getModelCheckBox().isSelected());
        assertEquals(container.getPaneMode(), PaneMode.DEPENDENCIES);
        assertFalse(container.getModelBanner().isVisible());
        assertTrue(container.getDependenciesController().isActive());
    }
}
