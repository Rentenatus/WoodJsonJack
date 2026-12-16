/* <copyright>
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * [http://www.eclipse.org/legal/epl-v20.html](http://www.eclipse.org/legal/epl-v20.html)
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.tree.control.JackMasterControl;
import de.jare.tree.settings.WoodSettings;
import de.jare.tree.settings.theme.AScheme;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import javax.swing.*;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;

/**
 * Container for two JackEditTree instances that can be shown side by side.
 * The checkbox controls whether the right instance is shown.
 */
public class JackEditTreeContainer extends JPanel {

    /** The split divider collapsed: zero - the right pane is REALLY gone, no pixel sliver stays. */
    private static final int COLLAPSED_DIVIDER_SIZE = 0;
    /** The split divider of the dependencies side by side view: slim like the diff mode - one calm look. */
    private static final int EXPANDED_DIVIDER_SIZE = 2;
    /** The split divider in diff mode: the pair reads as ONE merged view, not two glued trees. */
    private static final int DIFF_DIVIDER_SIZE = 2;
    private static final Dimension COLLAPSED_MIN_SIZE = new Dimension(0, 0);
    /** The collapsed right pane stays minimized to this many pixels (divider at width - 24). */
    private static final int COLLAPSED_RIGHT_PANE_PX = 24;
    private static final Dimension EXPANDED_MIN_SIZE = new Dimension(50, 50);
    /** Default trailing debounce of the link-overlay repaint (concept CONCEPT_TreeDiffView.md §13.1). */
    static final int DEFAULT_OVERLAY_REPAINT_DELAY_MS = 400;
    /**
     * The size this container may demand before the tab scroll pane switches on its fallback scroll bars: the
     * trees scroll in their own panes, the outer bar is only for genuinely small windows. The natural preferred
     * size would be driven by the widest tree row and ALL rows together - the bar would never go away.
     */
    private static final Dimension PREFERRED_TAB_SIZE = new Dimension(1000, 620);

    private final JackEditTree leftTree;
    private final JackEditTree rightTree;
    private final JSplitPane splitPane;
    private final javax.swing.JCheckBox depsToggle = new javax.swing.JCheckBox("Deps");
    private final javax.swing.JCheckBox diffToggle = new javax.swing.JCheckBox("Diff");
    private final javax.swing.JCheckBox modelToggle = new javax.swing.JCheckBox("Model");

    javax.swing.JCheckBox getDiffCheckBox() {
        return diffToggle;
    }

    javax.swing.JCheckBox getModelCheckBox() {
        return modelToggle;
    }

    javax.swing.JCheckBox getDepsCheckBox() {
        return depsToggle;
    }
    private final JPanel diffBanner;
    private final JLabel bannerKindLabel;
    private final JLabel bannerPairLabel;
    private final JButton bannerReportButton;
    private final JButton bannerTakeAllButton;
    private final JButton bannerRediffButton;
    private final JButton bannerCloseButton;
    private DiffViewController diffController;
    private boolean syncingToggles;
    private String lastStalenessText;
    // Dependencies mode (concept CONCEPT_ObjectPane_WoodLinks.md §11): the right pane as link-target
    // viewer while no diff is open - controller, status label, overlay with connection lines
    private DependenciesPaneController dependenciesController;
    private JLabel dependenciesStatusLabel;
    private JLayeredPane layeredPane;
    private DependenciesLinkOverlay linkOverlay;
    // Overlay repaint economy (concept docs/konzepte/CONCEPT_TreeDiffView.md §13.1): the overlay repaint is
    // debounced (trailing) and only armed while this container's tab is shown - an inactive tab cannot be
    // scrolled, so it must not repaint. WoodWindow arms/disarms via setOverlayRefreshActive on tab change.
    private boolean overlayRefreshActive = true;
    private int overlayRepaintDelayMs = DEFAULT_OVERLAY_REPAINT_DELAY_MS;
    private javax.swing.Timer overlayRepaintTimer;
    private int overlayRepaintCount;
    // Model mode (concept docs/konzepte/CONCEPT_ModelView.md): the right pane as model viewer;
    // exclusive with DIFF - opening one closes the other, closing MODEL restores lastMode
    private boolean modelOpen;
    private PaneMode lastMode = PaneMode.DEPENDENCIES;
    private JPanel modelBanner;
    private JLabel modelBannerLabel;

    private ModelViewController modelController;

    /**
     * Creates a container with two JackEditTree instances.
     *
     * @param master the master control for both trees.
     * @param leftRootName the name of the root node for the left tree.
     * @param rightRootName the name of the root node for the right tree.
     * @param propNames optional property names for both trees.
     */
    public JackEditTreeContainer(JackMasterControl master, String leftRootName, String rightRootName, String... propNames) {
        this.leftTree = new JackEditTree(master, leftRootName, propNames);
        this.rightTree = new JackEditTree(master, rightRootName, propNames);
        this.rightTree.setReadonly(true);

        this.leftTree.getLinkCheckBox().addActionListener(
                e -> { if (!syncingToggles) toggleLinkView(this.leftTree.getLinkCheckBox().isSelected()); }
        );
        this.rightTree.getLinkCheckBox().addActionListener(
                e -> { if (!syncingToggles) toggleLinkView(this.rightTree.getLinkCheckBox().isSelected()); }
        );

        // The diff segment of the right pane mode (concept docs/konzepte/CONCEPT_TreeDiffView.md): geometry is the role, this
        // container's live left tree is ours, the remembered side freezes as theirs. Selecting Dependencies or
        // deselecting Diff closes the diff view.
        TreeDiffSides.addChangeListener(this::refreshDiffSegments);

        // The model segment of the right pane mode (concept docs/konzepte/CONCEPT_ModelView.md): MODEL is
        // exclusive with DIFF - opening MODEL closes an open diff (the remembered side stays marked, the
        // Diff checkbox reopens it), opening DIFF closes MODEL.

        // The cherry red banner of the diff view (concept section 6/7): the mode surface above the split pane -
        // kind badge, pair description with staleness summary and the diff actions (report, take-all, re-diff,
        // close) live here while the view is open; the tree headers keep only what is per-tree. The Report button
        // is the one entry to the list dialogs: the popup opens the view directly, the dialogs are its list side.
        bannerKindLabel = new JLabel();
        bannerKindLabel.setFont(bannerKindLabel.getFont().deriveFont(Font.BOLD));
        bannerPairLabel = new JLabel();
        bannerPairLabel.setFont(bannerPairLabel.getFont().deriveFont(Font.BOLD));
        bannerReportButton = new JButton("Report...");
        bannerReportButton.setToolTipText("Show the delta ops of this pair as a precise list (report dialog)");
        bannerTakeAllButton = new JButton("Take all incoming");
        bannerTakeAllButton.setToolTipText("Apply all incoming theirs changes as one undo step");
        bannerRediffButton = new JButton("Re-diff");
        bannerRediffButton.setToolTipText("Run the same pair again with a fresh copy and fresh marks");
        bannerCloseButton = new JButton("x");
        bannerCloseButton.setToolTipText("Close the diff view and switch back to the dependencies view");
        bannerReportButton.addActionListener(e -> getDiffController().showReport(
                SwingUtilities.getWindowAncestor(this)));
        bannerTakeAllButton.addActionListener(e -> takeAllIncoming());
        bannerRediffButton.addActionListener(e -> getDiffController().rediff());
        bannerCloseButton.addActionListener(e -> {
            getDiffController().close();
            toggleLinkView(true);
        });
        final JPanel bannerWest = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        bannerWest.setOpaque(false);
        bannerWest.add(bannerKindLabel);
        bannerWest.add(bannerPairLabel);
        final JPanel bannerEast = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        bannerEast.setOpaque(false);
        bannerEast.add(bannerReportButton);
        bannerEast.add(bannerTakeAllButton);
        bannerEast.add(bannerRediffButton);
        bannerEast.add(bannerCloseButton);
        diffBanner = new JPanel(new BorderLayout());
        diffBanner.add(bannerWest, BorderLayout.WEST);
        diffBanner.add(bannerEast, BorderLayout.EAST);
        diffBanner.setVisible(false);

        // the model banner of the model view (concept CONCEPT_ModelView.md section 6): mode surface above
        // the split pane while MODEL is open - badge plus the description file name; closing goes through
        // the Model checkbox (the banner has no close button of its own)
        modelBanner = new JPanel(new BorderLayout());
        modelBannerLabel = new JLabel(" MODEL ");
        modelBannerLabel.setFont(modelBannerLabel.getFont().deriveFont(Font.BOLD));
        modelBanner.add(modelBannerLabel, BorderLayout.WEST);
        modelBanner.setVisible(false);

        this.splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftTree, rightTree);
        this.splitPane.setResizeWeight(0.5);
        this.splitPane.setContinuousLayout(true);
        this.splitPane.setOneTouchExpandable(false);

        this.leftTree.setMinimumSize(EXPANDED_MIN_SIZE);
        this.rightTree.setMinimumSize(COLLAPSED_MIN_SIZE);

        setLayout(new BorderLayout());
        // north: the diff banner plus the dependencies status line (dangling-link messages, §11.4)
        dependenciesStatusLabel = new JLabel(" ");
        dependenciesStatusLabel.setVisible(false);
        final JPanel north = new JPanel();
        north.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 2));
        final JPanel modeTogglePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        modeTogglePanel.add(depsToggle);
        modeTogglePanel.add(diffToggle);
        modeTogglePanel.add(modelToggle);
        depsToggle.addActionListener(e -> { if (!syncingToggles) onDepsToggle(depsToggle.isSelected()); });
        diffToggle.addActionListener(e -> { if (!syncingToggles) onDiffToggle(diffToggle.isSelected()); });
        modelToggle.addActionListener(e -> { if (!syncingToggles) onModelToggle(modelToggle.isSelected()); });
        north.add(modeTogglePanel);
        north.add(diffBanner);
        north.add(modelBanner);
        north.add(dependenciesStatusLabel);
        add(north, BorderLayout.NORTH);
        // center: the split pane with the transparent link-line overlay on top (glass pane, §11.5)
        linkOverlay = new DependenciesLinkOverlay(this);
        layeredPane = new JLayeredPane();
        layeredPane.add(splitPane, JLayeredPane.DEFAULT_LAYER);
        layeredPane.add(linkOverlay, JLayeredPane.PALETTE_LAYER);
        layeredPane.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                splitPane.setBounds(0, 0, layeredPane.getWidth(), layeredPane.getHeight());
                linkOverlay.setBounds(splitPane.getBounds());
            }
        });
        splitPane.setBounds(0, 0, PREFERRED_TAB_SIZE.width, PREFERRED_TAB_SIZE.height);
        linkOverlay.setBounds(splitPane.getBounds());
        add(layeredPane, BorderLayout.CENTER);

        dependenciesController = new DependenciesPaneController(this);
        dependenciesController.setStatusLabel(dependenciesStatusLabel);

        modelController = new ModelViewController(this);
        hookOverlayRepaint();

        toggleLinkView(false);
        refreshDiffSegments();
    }

    /**
     * The link-line overlay must repaint whenever a node bound moves: scrolling either tree
     * (viewport changes), expanding/collapsing rows, dragging the divider, resizing the pane.
     * The overlay computes its endpoints at paint time, so a repaint trigger is all it takes.
     */
    private void hookOverlayRepaint() {
        for (JackEditTree t : new JackEditTree[]{leftTree, rightTree}) {
            final JTree tree = t.getTree();
            if (tree.getParent() instanceof JViewport viewport) {
                if (t == leftTree) {
                    // left scroll moves the line starts: repaint immediately, no debounce
                    viewport.addChangeListener(e -> paintOverlayNow());
                } else {
                    viewport.addChangeListener(e -> repaintOverlay());
                }
            }
            tree.addTreeExpansionListener(new TreeExpansionListener() {
                @Override
                public void treeExpanded(TreeExpansionEvent e) {
                    repaintOverlay();
                }

                @Override
                public void treeCollapsed(TreeExpansionEvent e) {
                    repaintOverlay();
                }
            });
        }
        splitPane.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> repaintOverlay());
    }

    /**
     * Returns the controller of the Dependencies pane mode (right pane as link-target viewer).
     *
     * @return the dependencies controller, never null after construction
     */
    public DependenciesPaneController getDependenciesController() {
        return dependenciesController;
    }

    /**
     * Schedules a link-line overlay repaint (called by the dependencies/model/diff controllers after each sync
     * and by the repaint hooks). Debounced trailing (concept CONCEPT_TreeDiffView.md §13.1): a burst of scroll or
     * resize events collapses into one repaint. Does nothing while the tab refresh is disarmed (inactive tab)
     * or - when the container lives in a window at all - while it is not showing.
     */
    void repaintOverlay() {
        if (!overlayRefreshActive || linkOverlay == null) {
            return;
        }
        if (isDisplayable() && !isShowing()) {
            return;
        }
        if (overlayRepaintTimer == null) {
            overlayRepaintTimer = new javax.swing.Timer(overlayRepaintDelayMs, e -> paintOverlayNow());
        }
        overlayRepaintTimer.setDelay(overlayRepaintDelayMs);
        overlayRepaintTimer.setRepeats(false);
        overlayRepaintTimer.restart();
    }

    /**
     * Arms or disarms the overlay repaint refresh (concept §13.1): called by the tab change listener in
     * {@code WoodWindow} - an inactive tab cannot be scrolled, so it must not repaint. Arming paints once
     * immediately so the lines align right after the tab switch.
     *
     * @param active true while this container's tab is the selected one
     */
    void setOverlayRefreshActive(boolean active) {
        if (overlayRefreshActive == active) {
            return;
        }
        overlayRefreshActive = active;
        if (active) {
            paintOverlayNow();
        } else if (overlayRepaintTimer != null) {
            overlayRepaintTimer.stop();
        }
    }

    /**
     * @return true while the overlay repaint refresh is armed (tab shown)
     */
    boolean isOverlayRefreshActive() {
        return overlayRefreshActive;
    }

    /**
     * Sets the trailing debounce delay of the overlay repaint (tests use a long delay plus
     * {@link #flushOverlayRepaint()} for determinism).
     *
     * @param delayMs delay in ms (0 = immediate on flush)
     */
    void setOverlayRepaintDelayMs(int delayMs) {
        this.overlayRepaintDelayMs = Math.max(0, delayMs);
    }

    /**
     * Forces a pending debounced overlay repaint immediately (tests, activation).
     */
    void flushOverlayRepaint() {
        if (overlayRepaintTimer != null) {
            overlayRepaintTimer.stop();
        }
        if (overlayRefreshActive && linkOverlay != null) {
            paintOverlayNow();
        }
    }

    /**
     * @return how many overlay repaints actually ran (test probe for the debounce)
     */
    int getOverlayRepaintCount() {
        return overlayRepaintCount;
    }

    private void paintOverlayNow() {
        overlayRepaintCount++;
        if (linkOverlay != null) {
            linkOverlay.repaint();
        }
    }

    /**
     * Switches the Dependencies mode on/off with the pane state: active while the right pane is
     * visible and no diff view is open (the diff mode stays exclusive, §11.1).
     */
    void updateDependenciesMode() {
        refreshDepsSegments();
        if (dependenciesController == null) {
            return;
        }
        final boolean diffOpen = diffController != null && diffController.isOpen();
        final boolean paneVisible = rightTree.isVisible() && rightTree.getLinkCheckBox().isSelected();
        final boolean dependencies = paneVisible && !diffOpen && !modelOpen;
        if (dependencies) {
            dependenciesController.activate();
        } else {
            dependenciesController.deactivate();
        }
        if (dependenciesStatusLabel != null) {
            dependenciesStatusLabel.setVisible(dependencies);
        }
        if (linkOverlay != null) {
            // the soft connection line is shared by the overlay modes: DEPENDENCIES, MODEL and DIFF
            // (concept docs/konzepte/CONCEPT_TreeDiffView.md §13: counterpart lines in the diff view)
            linkOverlay.setActive(dependencies || modelOpen || diffOpen);
        }
    }

    /**
     * Handles the Diff segment of the pane mode: selected opens the diff view of this container (ours = this
     * container's left tree, theirs = the remembered side, W3 when ours carries an import state, else W2);
     * deselected closes it and falls back to the dependencies view.
     */
    private void onDiffToggle(boolean selected) {
        if (syncingToggles) {
            return;
        }
        if (selected) {
            if (!openDiffFromSegment()) {
                syncingToggles = true;
                diffToggle.setSelected(false);
                syncingToggles = false;
            }
            onDiffOpened();
        } else {
            getDiffController().close();
            toggleLinkView(true);
        }
    }

    /**
     * Opens the diff view from the segment control: this container is ours, the remembered side is theirs.
     *
     * @return true when the view opened; false when no pair exists (nothing marked or the marked root is this
     * container's own root) - the caller reverts the toggle.
     */
    private boolean openDiffFromSegment() {
        final de.jare.jsoncasted.editor.core.EditTree oursTree = leftTree.getModel().getEditTree();
        final de.jare.jsoncasted.editor.core.EditNodeAbstract theirs
                = TreeDiffSides.getRemembered();
        if (oursTree == null || theirs == null || theirs == oursTree.getRoot()) {
            return false;
        }
        final DiffViewController.Kind kind = oursTree.hasBaseSnapshot()
                ? DiffViewController.Kind.W3 : DiffViewController.Kind.W2;
        if (getDiffController().isOpen()) {
            getDiffController().close();
        }
        // phase 10: a cross-world theirs (an isolated stand among the tabs) picks through the
        // identity translation - same-world pairs stay verbatim
        de.jare.jsoncasted.editor.merge.PickIdentityTranslation pickTranslation = null;
        final de.jare.jsoncasted.editor.core.EditTree theirsTree = TreeDiffSides.getRememberedTree();
        final java.awt.Window ancestor = javax.swing.SwingUtilities.getWindowAncestor(this);
        if (theirsTree != null && ancestor instanceof WoodWindow woodWindow) {
            try {
                pickTranslation = DiffViewController.crossWorldTranslationOf(
                        woodWindow, oursTree, theirsTree);
            } catch (de.jare.jsoncasted.io.JsonParseException ex) {
                pickTranslation = null;
            }
        }
        getDiffController().open(oursTree, theirs, kind, pickTranslation);
        if (getDiffController().isOpen()) {
            // this container just paired with the marked side: the marked side can run the same pair again
            TreeDiffSides.rememberPartner(oursTree.getRoot(), leftTree.getModel());
        }
        return getDiffController().isOpen();
    }

    /**
     * Runs the take-all of the open W3 view and reports the outcome (concept docs/konzepte/CONCEPT_TreeDiffView.md section 7):
     * the batch applies as one undo step; radiating changes wait for individual picks.
     */
    private void takeAllIncoming() {
        final String result = getDiffController().takeAllIncoming();
        if (result != null) {
            javax.swing.JOptionPane.showMessageDialog(this, result, "Take all incoming",
                    javax.swing.JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /**
     * Refreshes the Diff segments of both tree headers from the marked side and the view state: enabled when a
     * different tree is marked, selected while the diff view is open, and the tooltip names the pair and kind.
     */
    void refreshDiffSegments() {
        final de.jare.jsoncasted.editor.core.EditNodeAbstract theirs = TreeDiffSides.getRemembered();
        final de.jare.jsoncasted.editor.core.EditTree oursTree
                = leftTree.getModel() != null ? leftTree.getModel().getEditTree() : null;
        final boolean enabled = theirs != null && oursTree != null && theirs != oursTree.getRoot();
        final DiffViewController controller = getDiffController();
        final boolean open = controller.isOpen();
        String tooltip = "Show the tree diff view in this tab (mark a side in the root popup first)";
        if (enabled) {
            final DiffViewController.Kind kind = oursTree.hasBaseSnapshot()
                    ? DiffViewController.Kind.W3 : DiffViewController.Kind.W2;
            tooltip = kind.getLabel() + " against " + TreeDiffSides.describe(theirs)
                    + (TreeDiffSides.isRememberedAsLeft() ? " (marked as left)" : " (marked as right)");
        }
        syncingToggles = true;
        diffToggle.setEnabled(enabled);
        diffToggle.setSelected(open);
        diffToggle.setToolTipText(tooltip);
        syncingToggles = false;
        refreshDiffBanner();
    }

    /**
     * Refreshes the cherry red banner from the controller: visible while the diff view is open, with the kind
     * badge, the pair description plus staleness summary and the diff actions (report in both kinds, take-all
     * only in W3).
     */
    private void refreshDiffBanner() {
        final DiffViewController controller = getDiffController();
        if (!controller.isOpen()) {
            diffBanner.setVisible(false);
            revalidate();
            return;
        }
        applyBannerColors();
        bannerKindLabel.setText(" " + controller.getKind().getBadge() + " ");
        final int stale = controller.countStaleLeftMarks();
        final String suffix = stale > 0
                ? "  \u2014  " + stale + " of " + controller.getLeftMarkCount() + " marks outdated" : "";
        final String text = (controller.getPairText() == null ? "" : controller.getPairText()) + suffix;
        if (!text.equals(lastStalenessText)) {
            lastStalenessText = text;
            bannerPairLabel.setText(text);
        }
        bannerTakeAllButton.setEnabled(controller.getKind() == DiffViewController.Kind.W3);
        if (!diffBanner.isVisible()) {
            diffBanner.setVisible(true);
            revalidate();
        }
    }

    /**
     * Applies the banner theme colors: dark cherry red with white text in BOTH schemes - the banner does not
     * follow the system colors (theme keys back.diff.banner / fore.diff.banner.text carry identical values).
     */
    private void applyBannerColors() {
        final String prefix = WoodSettings.INSTANCE.getColorPrefix();
        final Color back = WoodSettings.INSTANCE.getShownTheme().getColor(prefix + AScheme.BACK_DIFF_BANNER);
        final Color text = WoodSettings.INSTANCE.getShownTheme().getColor(prefix + AScheme.FORE_DIFF_BANNER_TEXT);
        if (back != null) {
            diffBanner.setBackground(back);
        }
        if (text != null) {
            bannerKindLabel.setForeground(text);
            bannerPairLabel.setForeground(text);
        }
    }

    /**
     * Updates the staleness summary of the open view's banner (concept docs/konzepte/CONCEPT_TreeDiffView.md section 5): the
     * left tree's tick counts its stale marks and hands the numbers over; the banner recomputes its line from the
     * controller state. Re-diff clears the line by itself (fresh marks).
     *
     * @param stale the number of left marks whose node changed since the diff.
     * @param total the total number of left marks.
     */
    void updateDiffStaleness(int stale, int total) {
        if (getDiffController().isOpen()) {
            refreshDiffBanner();
        }
    }

    /**
     * Handles the Model segment of the pane mode (concept docs/konzepte/CONCEPT_ModelView.md): selected opens
     * the model view of this container (closing an open diff - the remembered side stays marked, so the Diff
     * checkbox reopens the pair); deselected closes the model view and restores {@link #lastMode}.
     *
     * @param selected when true, the model view opens.
     */
    private void onModelToggle(boolean selected) {
        if (syncingToggles) {
            return;
        }
        if (selected) {
            if (getDiffController().isOpen()) {
                lastMode = PaneMode.DIFF;
                getDiffController().close();
            } else {
                lastMode = PaneMode.DEPENDENCIES;
            }
            modelOpen = true;
            showModelPane();
        } else {
            closeModelView(true);
        }
        refreshModelSegments();
        updateDependenciesMode();
    }

    /**
     * Expands the right pane for the model view: same slim divider as the dependencies view, link checkbox
     * checked under the sync guard (it means "right pane visible" in either overlay mode), model banner on.
     */
    void showModelPane() {
        syncingToggles = true;
        leftTree.getLinkCheckBox().setSelected(true);
        rightTree.getLinkCheckBox().setSelected(true);
        syncingToggles = false;
        rightTree.setVisible(true);
        rightTree.setMinimumSize(EXPANDED_MIN_SIZE);
        splitPane.setDividerSize(EXPANDED_DIVIDER_SIZE);
        splitPane.setEnabled(true);
        SwingUtilities.invokeLater(() -> {
            splitPane.setResizeWeight(0.5);
            splitPane.setDividerLocation(0.5);
        });
        if (modelBanner != null) {
            modelBanner.setVisible(true);
        }
        if (modelController != null) {
            modelController.activate();
        }
        revalidate();
        repaint();
    }

    /**
     * Closes the model view: banner off, mode flag cleared, and the right pane returns to {@link #lastMode} -
     * when that was DIFF and a side is still marked, the diff pair reopens (back to diffing); otherwise the
     * dependencies view shows.
     *
     * @param restoreLast when true, {@link #lastMode} is restored; when false, the dependencies view shows.
     */
    /**
     * Closes the model view when it is open (the diff view replaces it). The Model checkbox follows via
     * {@link #refreshModelSegments()} inside {@link #closeModelView(boolean)}.
     */
    void closeModelIfOpen() {
        if (modelOpen) {
            closeModelView(false);
        }
    }

    /**
     * Common tail of every diff-open path (Diff checkbox, popup W2/W3, controller): the model view closes,
     * the dependencies overlay turns off (Deps checkbox unchecked) and the mode segments refresh (Diff checked).
     */
    void onDiffOpened() {
        closeModelIfOpen();
        updateDependenciesMode();
        refreshDiffSegments();
    }

    private void closeModelView(boolean restoreLast) {
        modelOpen = false;
        if (modelBanner != null) {
            modelBanner.setVisible(false);
        }
        if (modelController != null) {
            modelController.deactivate();
        }
        refreshModelSegments();
        if (restoreLast && lastMode == PaneMode.DIFF && !getDiffController().isOpen()
                && TreeDiffSides.hasRemembered()) {
            openDiffFromSegment();
            updateDependenciesMode();
            return;
        }
        toggleLinkView(true);
        updateDependenciesMode();
    }

    /**
     * Handles the Deps segment of the pane mode: selected switches the right pane to the dependencies
     * view - an open model view or diff is closed first, then the pane expands; deselected collapses
     * the right pane (the dependencies mode IS the visible right pane without diff/model).
     *
     * @param selected when true, the dependencies view shows.
     */
    private void onDepsToggle(boolean selected) {
        if (syncingToggles) {
            return;
        }
        if (selected) {
            if (modelOpen) {
                closeModelView(false);
            }
            if (getDiffController().isOpen()) {
                getDiffController().close();
            }
            lastMode = PaneMode.DEPENDENCIES;
            toggleLinkView(true);
        } else {
            toggleLinkView(false);
        }
        updateDependenciesMode();
    }

    /**
     * Refreshes the Deps segment of the mode toggle row from the pane state: checked while the right pane
     * is visible and neither a diff nor the model view is open - exactly the dependencies mode.
     */
    private void refreshDepsSegments() {
        final boolean diffOpen = diffController != null && diffController.isOpen();
        final boolean deps = rightTree.isVisible() && rightTree.getLinkCheckBox().isSelected()
                && !diffOpen && !modelOpen;
        syncingToggles = true;
        depsToggle.setSelected(deps);
        depsToggle.setToolTipText(deps
                ? "Dependencies view active - the right pane shows the link targets of the left tree"
                : "Show the link targets of the left tree in the right pane (Dependencies view)");
        syncingToggles = false;
    }

    /**
     * Refreshes the Model segments of both tree headers from the mode state.
     */
    void refreshModelSegments() {
        syncingToggles = true;
        modelToggle.setSelected(modelOpen);
        modelToggle.setToolTipText(modelOpen
                ? "Close the model view (right pane shows the model description)"
                : "Show the model (description file) in this tab's right pane");
        syncingToggles = false;
    }

    /**
     * Returns the current right pane mode of this container.
     *
     * @return MODEL while the model view is open, DIFF while the diff view is open, else DEPENDENCIES.
     */
    public PaneMode getPaneMode() {
        if (modelOpen) {
            return PaneMode.MODEL;
        }
        if (diffController != null && diffController.isOpen()) {
            return PaneMode.DIFF;
        }
        return PaneMode.DEPENDENCIES;
    }

    /**
     * @return true while the model view is open.
     */
    public boolean isModelOpen() {
        return modelOpen;
    }

    /**
     * @return the model banner (tests), never null after construction.
     */
    JPanel getModelBanner() {
        return modelBanner;
    }

    /**
     * @return the model banner label (tests), never null after construction.
     */
    JLabel getModelBannerLabel() {
        return modelBannerLabel;
    }

    /**
     * Returns the controller of the Model pane mode (right pane as model-description viewer).
     *
     * @return the model controller, never null after construction
     */
    public ModelViewController getModelController() {
        return modelController;
    }

    /**
     * Returns the diff view controller of this container, created lazily.
     *
     * @return the controller, never null.
     */
    public DiffViewController getDiffController() {
        if (diffController == null) {
            diffController = new DiffViewController(this);
        }
        return diffController;
    }

    /**
     * Expands the right pane for the diff view without firing a mode switch: the diff mode shows the pane like the
     * dependencies view does, but with the merged thin divider - the pair reads as ONE view. The link checkbox means
     * "right pane visible" (either mode), so it is checked here - under the sync guard, otherwise its listener
     * would treat the open diff as a switch back to dependencies.
     */
    void showDiffPane() {
        syncingToggles = true;
        leftTree.getLinkCheckBox().setSelected(true);
        rightTree.getLinkCheckBox().setSelected(true);
        syncingToggles = false;
        rightTree.setVisible(true);
        rightTree.setMinimumSize(EXPANDED_MIN_SIZE);
        splitPane.setDividerSize(DIFF_DIVIDER_SIZE);
        splitPane.setEnabled(true);
        SwingUtilities.invokeLater(() -> {
            splitPane.setResizeWeight(0.5);
            splitPane.setDividerLocation(0.5);
        });
        revalidate();
        repaint();
    }

    /**
     * Enables or disables the side by side view of the two trees. The checkbox is pure visibility: while a diff
     * view is open, unchecking only hides the right pane - the diff (copy, marks, banner) survives and comes back
     * unchanged on re-check. The diff itself ends only through the Diff checkbox or the banner's x.
     *
     * @param enabled when true, the right instance is shown.
     */
    private void toggleLinkView(boolean enabled) {
        leftTree.getLinkCheckBox().setSelected(enabled);
        rightTree.getLinkCheckBox().setSelected(enabled);

        if (diffController != null && diffController.isOpen()) {
            if (enabled) {
                // the right pane reappears with the frozen copy, the thin divider included
                showDiffPane();
            } else {
                collapseRightPane();
            }
            revalidate();
            repaint();
            updateDependenciesMode();
            return;
        }

        if (modelOpen) {
            if (enabled) {
                // the right pane reappears with the model tree, slim divider like the dependencies view
                showModelPane();
            } else {
                collapseRightPane();
            }
            revalidate();
            repaint();
            updateDependenciesMode();
            return;
        }

        if (enabled) {
            rightTree.setVisible(true);
            rightTree.setMinimumSize(EXPANDED_MIN_SIZE);
            splitPane.setDividerSize(EXPANDED_DIVIDER_SIZE);
            splitPane.setEnabled(true);

            SwingUtilities.invokeLater(() -> {
                splitPane.setResizeWeight(0.5);
                splitPane.setDividerLocation(0.5);
            });
        } else {
            collapseRightPane();
        }

        revalidate();
        repaint();
        updateDependenciesMode();
    }

    /**
     * Collapses the right pane completely: invisible, minimum size zero, the divider fully
     * gone and dead, all width to the left tree. The ONE central method - the constructor's
     * fresh tabs, the link toggle and the diff close all run through here, so the collapsed
     * look stays uniform everywhere.
     */
    private void collapseRightPane() {
        rightTree.setVisible(false);
        rightTree.setMinimumSize(COLLAPSED_MIN_SIZE);
        splitPane.setDividerSize(COLLAPSED_DIVIDER_SIZE);
        splitPane.setEnabled(false);
        SwingUtilities.invokeLater(() -> {
            splitPane.setDividerLocation(1.0);
            splitPane.setResizeWeight(1.0);
        });
    }

    /**
     * Caps the demanded size at {@link #PREFERRED_TAB_SIZE}: the tab scroll pane compares this with its viewport -
     * above the cap the fallback scroll bars appear, below the container simply fills the window.
     *
     * @return the capped preferred size, never null.
     */
    @Override
    public Dimension getPreferredSize() {
        final Dimension natural = super.getPreferredSize();
        return new Dimension(
                Math.min(natural.width, PREFERRED_TAB_SIZE.width),
                Math.min(natural.height, PREFERRED_TAB_SIZE.height));
    }

    /**
     * Returns the left tree.
     *
     * @return the left JackEditTree.
     */
    public JackEditTree getLeftTree() {
        return leftTree;
    }

    /**
     * Returns the right tree.
     *
     * @return the right JackEditTree.
     */
    public JackEditTree getRightTree() {
        return rightTree;
    }

    /**
     * Sets the read-only mode for both trees.
     *
     * @param readonly when true, both trees are read-only.
     */
    public void setReadonly(boolean readonly) {
        leftTree.setReadonly(readonly);
        rightTree.setReadonly(true);
    }

    /**
     * Returns whether the trees are in read-only mode.
     *
     * @return true when the trees are read-only.
     */
    public boolean isReadonly() {
        return leftTree.isReadonly();
    }

    public javax.swing.JSplitPane getSplitPane() {
        return splitPane;

    }
}
