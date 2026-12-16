/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import javax.swing.JComponent;

/**
 * Transparent overlay on top of the editor container's split pane (concept
 * docs/concepts/CONCEPT_ObjectPane_WoodLinks.md §11.5): in the {@code Dependencies} mode it
 * renders a soft connection line between the link stub in the left tree and its target in the
 * right tree (endpoints from {@link DependenciesPaneController#linkLineEndpoints}), in the
 * {@code MODEL} mode the declaration lines (endpoints from
 * {@link ModelViewController#modelLinePairs}), and in the {@code DIFF} mode the counterpart
 * lines of shifted trees (endpoints from {@link DiffViewController#diffLinePairs}, concept
 * docs/concepts/CONCEPT_TreeDiffView.md §13). Inactive (pane hidden, nothing selected) it
 * paints nothing.
 *
 * @author Janusch Rentenatus
 */
public class DependenciesLinkOverlay extends JComponent {

    private static final Color LINE_COLOR = new Color(70, 130, 180, 110);

    private final JackEditTreeContainer container;
    private boolean active;

    /**
     * Creates the overlay for the given container.
     *
     * @param container the host container (its dependencies controller supplies the endpoints)
     */
    public DependenciesLinkOverlay(JackEditTreeContainer container) {
        this.container = container;
        setOpaque(false);
        setVisible(true);
    }

    /**
     * Enables or disables the overlay painting (dependencies mode on/off).
     *
     * @param active true to paint the connection line
     */
    public void setActive(boolean active) {
        this.active = active;
        repaint();
    }

    /**
     * @return true when the overlay paints
     */
    public boolean isActive() {
        return active;
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (!active) {
            return;
        }
        final Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setComposite(AlphaComposite.SrcOver.derive(0.8f));
            g2.setStroke(new BasicStroke(1.5f));
            g2.setColor(LINE_COLOR);
            final int midX = container.getSplitPane().getDividerLocation() + 16;
            if (container.getPaneMode() == PaneMode.MODEL) {
                final ModelViewController modelController = container.getModelController();
                final java.util.List<Rectangle[]> pairs =
                        modelController == null ? null : modelController.modelLinePairs(this);
                if (pairs == null || pairs.isEmpty()) {
                    return;
                }
                for (Rectangle[] ends : pairs) {
                    drawLink(g2, ends[0], ends[1], midX);
                }
            } else if (container.getPaneMode() == PaneMode.DIFF) {
                final DiffViewController diffController = container.getDiffController();
                final java.util.List<Rectangle[]> pairs =
                        diffController == null ? null : diffController.diffLinePairs(this);
                if (pairs == null || pairs.isEmpty()) {
                    return;
                }
                for (Rectangle[] ends : pairs) {
                    drawLink(g2, ends[0], ends[1], midX);
                }
            } else {
                final DependenciesPaneController controller = container.getDependenciesController();
                final Rectangle[] ends = controller == null ? null : controller.linkLineEndpoints(this);
                if (ends == null) {
                    return;
                }
                drawLink(g2, ends[0], ends[1], midX);
            }
        } finally {
            g2.dispose();
        }
    }

    private static void drawLink(Graphics2D g2, Rectangle a, Rectangle b, int midX) {
        final int x1 = a.x + a.width;
        final int y1 = a.y + a.height / 2;
        final int x2 = Math.max(b.x, midX + 8);
        final int y2 = b.y + b.height / 2;
        g2.drawLine(x1, y1, midX, y1);
        g2.drawLine(midX, y1, midX, y2);
        g2.drawLine(midX, y2, x2, y2);
        g2.fillOval(x1 - 2, y1 - 2, 5, 5);
        g2.fillOval(x2 - 2, y2 - 2, 5, 5);

    }
}
