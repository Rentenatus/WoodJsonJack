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
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * Tests for the overlay repaint economy (concept docs/concepts/tree-diff-view.md §13.1):
 * the link-overlay repaint is debounced trailing, only armed while the tab is shown
 * ({@link JackEditTreeContainer#setOverlayRefreshActive(boolean)}), and arming paints once
 * immediately so the lines align after a tab switch.
 *
 * @author Janusch Rentenatus
 */
public class JackEditTreeContainerOverlayNGTest {

    private static JackEditTreeContainer newContainer() throws Exception {
        final EditTree left = JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse("{\"a\": 1}", JsonDebugLevel.SIMPLE), "this");
        final JackEditTreeContainer container = new JackEditTreeContainer(new JackMasterControl(), "this", "this");
        container.getLeftTree().getTree().setModel(new JackTreeModel(left));
        return container;
    }

    /**
     * A burst of repaint requests collapses into ONE actual repaint; flush() forces it
     * deterministically (long delay, no EDT timer race).
     */
    @Test
    public void debounceCollapsesBurstIntoOneRepaint() throws Exception {
        final JackEditTreeContainer container = newContainer();
        container.setOverlayRepaintDelayMs(60_000);

        container.repaintOverlay();
        container.repaintOverlay();
        container.repaintOverlay();
        assertEquals(container.getOverlayRepaintCount(), 0, "debounced: nothing painted yet");

        container.flushOverlayRepaint();
        assertEquals(container.getOverlayRepaintCount(), 1, "flush forces exactly one repaint");

        container.flushOverlayRepaint();
        assertEquals(container.getOverlayRepaintCount(), 2, "every flush paints once");
    }

    /**
     * The short timer fires on the EDT by itself.
     */
    @Test
    public void shortTimerFiresOnEdt() throws Exception {
        final JackEditTreeContainer container = newContainer();
        container.setOverlayRepaintDelayMs(30);
        container.repaintOverlay();
        // The EDT timer is asynchronous — poll (pumping the EDT) instead of a fixed sleep: in a
        // loaded surefire fork the timer event can arrive later than a hardcoded 250 ms.
        final long deadline = System.currentTimeMillis() + 5000;
        while (container.getOverlayRepaintCount() == 0 && System.currentTimeMillis() < deadline) {
            SwingUtilities.invokeAndWait(() -> { });
            Thread.sleep(20);
        }
        assertEquals(container.getOverlayRepaintCount(), 1, "the debounce timer painted once");
    }

    /**
     * Inactive tab (refresh disarmed): neither scheduled nor flushed repaints run. Arming again
     * paints exactly once immediately (lines align after the tab switch); arming an already
     * armed container is a no-op.
     */
    @Test
    public void inactiveTabDoesNotRepaintAndActivationPaintsOnce() throws Exception {
        final JackEditTreeContainer container = newContainer();
        container.setOverlayRepaintDelayMs(60_000);

        container.setOverlayRefreshActive(false);
        assertFalse(container.isOverlayRefreshActive());
        container.repaintOverlay();
        container.flushOverlayRepaint();
        assertEquals(container.getOverlayRepaintCount(), 0, "inactive tab paints nothing");

        container.setOverlayRefreshActive(true);
        assertTrue(container.isOverlayRefreshActive());
        assertEquals(container.getOverlayRepaintCount(), 1, "arming paints once immediately");

        container.setOverlayRefreshActive(true);
        assertEquals(container.getOverlayRepaintCount(), 1, "re-arming an armed container is a no-op");
    }
}
