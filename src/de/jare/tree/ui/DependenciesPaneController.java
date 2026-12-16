/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditLinkingSet;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditNodePropertyArr;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.lang.JsonTerms;
import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.ProjectFileService;
import de.jare.tree.control.model.JackTreeModel;
import java.awt.Rectangle;
import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Function;
import javax.swing.JLabel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeModel;
import javax.swing.tree.TreePath;

/**
 * Controller of the {@code Dependencies} pane mode (concept
 * docs/konzepte/CONCEPT_ObjectPane_WoodLinks.md §11): while the right pane is visible and no
 * diff view is open, a simple click on a link reference stub in the left tree (this) selects
 * the link target in the right tree (theirs). A link into another file switches the right
 * tree's model to that file's tree.
 *
 * <p>Resolution order: tree-local {@link EditLinkingSet#findLinkTarget} first, then the
 * bundle-wide {@link EditBundle#resolveLink} (cross-provider, shared tree), then the
 * single-file fallback via a tree opener (synonym → open the provider file on demand, e.g.
 * from the retained {@code _woodProviders} node). Dangling links never touch the right
 * pane's selection (no flicker) - they are reported on a status label only.</p>
 *
 * <p>Sync is debounced ({@link #DEFAULT_SYNC_DELAY_MS}, configurable) so rapid clicking does
 * not thrash the right pane; {@link #flush()} forces a pending sync (tests). Navigation is
 * selection only - no edit command, so undo and the change journal stay untouched. A small
 * back stack ({@link #back()}) returns to the previously shown tree.</p>
 *
 * @author Janusch Rentenatus
 */
public class DependenciesPaneController {

    /** Default debounce before the right pane selection syncs after a selection change. */
    public static final int DEFAULT_SYNC_DELAY_MS = 400;


    /**
     * Result of one link resolution.
     *
     * @param tree the tree holding the target (null when dangling)
     * @param target the resolved target node (null when dangling)
     * @param link the qualified link string
     * @param dangling true when the link could not be resolved
     */
    public record LinkResolution(EditTree tree, EditNodeAbstract target, String link, boolean dangling) {
    }

    private final JackEditTreeContainer container;
    private final TreeSelectionListener selectionListener = this::onSelection;
    private final Deque<TreeModel> backStack = new ArrayDeque<>();

    private EditBundle bundle;
    /** Lazily opened enclosing bundle of the left file (single-file open inside a bundle folder). */
    private EditBundle enclosingBundle;
    private Function<String, EditTree> treeOpener;
    private JLabel statusLabel;
    private int syncDelayMs = DEFAULT_SYNC_DELAY_MS;
    private Timer debounceTimer;
    private EditNodeAbstract pendingStub;
    private EditNodeAbstract currentStub;
    private EditNodeAbstract currentTarget;
    private boolean active;

    /**
     * Creates the controller for the given container. Not active until {@link #activate()}.
     *
     * @param container the editor container whose left/right trees this controller drives
     */
    public DependenciesPaneController(JackEditTreeContainer container) {
        this.container = container;
    }

    /**
     * Sets the edit bundle used for cross-provider link resolution (null for single-file tabs).
     *
     * @param bundle the session bundle, or null
     */
    public void setBundle(EditBundle bundle) {
        this.bundle = bundle;
        // the renderer resolves cross-file link targets for the display text (luxury variant):
        // tree-local links resolve via the tree's own linking set, bundle links via this resolver
        JsonJackTreeCellRenderer.CROSS_LINK_RESOLVER = bundle == null ? null : bundle::resolveLink;
    }

    /**
     * Sets the opener for the single-file fallback: synonym → the provider's EditTree, opening
     * the file on demand when needed (from the retained {@code _woodProviders} mapping).
     *
     * @param treeOpener synonym to tree, may return null
     */
    public void setTreeOpener(Function<String, EditTree> treeOpener) {
        this.treeOpener = treeOpener;
    }

    /**
     * Sets the status label for dangling-link messages.
     *
     * @param statusLabel the label, or null
     */
    public void setStatusLabel(JLabel statusLabel) {
        this.statusLabel = statusLabel;
    }

    /**
     * Sets the debounce delay before the right pane syncs.
     *
     * @param syncDelayMs delay in ms (0 = immediate on flush)
     */
    public void setSyncDelayMs(int syncDelayMs) {
        this.syncDelayMs = Math.max(0, syncDelayMs);
    }

    /**
     * @return true while the dependencies mode is active (listener attached)
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Activates the mode: selection changes in the left tree schedule a right-pane sync.
     */
    public void activate() {
        if (active) {
            return;
        }
        active = true;
        container.getLeftTree().getTree().addTreeSelectionListener(selectionListener);
        // the selection may already hold a link stub (the mode was switched on with it selected) -
        // an unchanged selection fires no event, so schedule the current stub explicitly
        final EditNodeAbstract current = selectedLinkStub();
        if (current != null) {
            schedule(current);
        }
    }

    /**
     * Deactivates the mode and cancels a pending sync.
     */
    public void deactivate() {
        active = false;
        stopTimer();
        pendingStub = null;
        container.getLeftTree().getTree().removeTreeSelectionListener(selectionListener);
    }

    private void onSelection(TreeSelectionEvent e) {
        if (!active) {
            return;
        }
        final EditNodeAbstract stub = selectedLinkStub();
        if (stub != null) {
            schedule(stub);
        } else {
            stopTimer();
            pendingStub = null;
            clearStatus();
        }
    }

    /**
     * Returns the first selected link reference stub of the left tree, or null.
     *
     * @return the selected stub, or null when the selection holds no link
     */
    public EditNodeAbstract selectedLinkStub() {
        final TreePath[] paths = container.getLeftTree().getTree().getSelectionPaths();
        if (paths == null) {
            return null;
        }
        for (TreePath path : paths) {
            if (path.getLastPathComponent() instanceof DefaultMutableTreeNode dmtn
                    && dmtn.getUserObject() instanceof EditNodeAbstract node) {
                // a directly selected stub (e.g. inside an array listing - those keep their rows)
                if (node.isLinkReference()
                        && node.getLinkTarget() != null && !node.getLinkTarget().isEmpty()) {
                    return node;
                }
                // a selected property row whose link object child is compacted away (no own swing row)
                if (node instanceof EditNodeProperty prop && !(node instanceof EditNodePropertyArr)) {
                    for (int i = 0; i < prop.getChildCount(); i++) {
                        if (prop.getChildAt(i) instanceof EditNodeObject obj && obj.isLinkReference()
                                && obj.getLinkTarget() != null && !obj.getLinkTarget().isEmpty()) {
                            return obj;
                        }
                    }
                }
            }
        }
        return null;
    }

    private void schedule(EditNodeAbstract stub) {
        pendingStub = stub;
        if (debounceTimer == null) {
            debounceTimer = new Timer(syncDelayMs, ev -> syncNow());
        }
        debounceTimer.setDelay(syncDelayMs);
        debounceTimer.setRepeats(false);
        debounceTimer.restart();
    }

    private void stopTimer() {
        if (debounceTimer != null) {
            debounceTimer.stop();
        }
    }

    /**
     * Forces a pending sync immediately (tests, and callers that want no debounce).
     */
    public void flush() {
        stopTimer();
        syncNow();
    }

    private void syncNow() {
        final EditNodeAbstract stub = pendingStub;
        pendingStub = null;
        if (stub == null) {
            return;
        }
        final LinkResolution result = resolve(stub);
        apply(stub, result);
    }

    /**
     * Resolves the link of the given stub: tree-local first, then bundle-wide, then the
     * single-file opener fallback.
     *
     * @param stub the reference stub
     * @return the resolution, dangling when unresolvable
     */
    public LinkResolution resolve(EditNodeAbstract stub) {
        final String link = stub.getLinkTarget();
        if (link == null || link.isEmpty()) {
            return new LinkResolution(null, null, "", true);
        }
        final EditTree left = leftEditTree();
        if (left != null && left.getLinkingSet() != null) {
            final EditNodeAbstract hit = left.getLinkingSet().findLinkTarget(link);
            if (hit != null) {
                return new LinkResolution(left, hit, link, false);
            }
        }
        if (bundle != null) {
            final EditNodeAbstract hit = bundle.resolveLink(link);
            if (hit != null) {
                return new LinkResolution(treeOfLink(link, hit, left), hit, link, false);
            }
        } else {
            // no session bundle, but the left file sits inside a bundle folder: open that bundle
            // lazily and resolve through it - resolution works no matter which of the bundle's
            // files is open (the bundle is finished long before, one of its files is open)
            final EditBundle enclosing = enclosingBundle();
            if (enclosing != null) {
                final EditNodeAbstract hit = enclosing.resolveLink(link);
                if (hit != null) {
                    return new LinkResolution(treeOwningLink(enclosing, link, hit, left), hit, link, false);
                }
            }
        }
        if (treeOpener != null) {
            final String provider = providerOf(link);
            if (provider != null) {
                final EditTree opened = treeOpener.apply(provider);
                if (opened != null && opened.getLinkingSet() != null) {
                    EditNodeAbstract hit = opened.getLinkingSet().findLinkTarget(link);
                    if (hit == null) {
                        hit = opened.getLinkingSet().getUnmodifiableObjectIdMap().get(link);
                    }
                    if (hit == null) {
                        // the single-file opener loads the provider under its own default name
                        // ("this"), so the qualified link "synonym::id" misses - match by id suffix
                        hit = findByIdSuffix(opened.getLinkingSet(), link);
                    }
                    if (hit != null) {
                        return new LinkResolution(opened, hit, link, false);
                    }
                }
            }
        }
        return new LinkResolution(null, null, link, true);
    }

    private void apply(EditNodeAbstract stub, LinkResolution result) {
        if (result.dangling() || result.target() == null) {
            // no flicker: the right pane keeps its selection, the message goes to the status label
            setStatus("unresolved: " + result.link());
            return;
        }
        clearStatus();
        final JTree right = container.getRightTree().getTree();
        // swap only when the right pane does not already show the target's tree - repeated
        // same-file clicks then cost just a selection, no rebuild
        if (!(right.getModel() instanceof JackTreeModel jtm) || jtm.getEditTree() != result.tree()) {
            backStack.push(right.getModel());
            right.setModel(new JackTreeModel(result.tree()));
        }
        selectIn(right, result.target());
        currentStub = stub;
        currentTarget = result.target();
        repaintOverlay();
    }

    private void selectIn(JTree tree, EditNodeAbstract node) {
        if (!(tree.getModel() instanceof JackTreeModel model)) {
            return;
        }
        final DefaultMutableTreeNode swingNode = JackTreeModel.swingAnchorOf(model, node);
        if (swingNode == null) {
            return;
        }
        final TreePath path = new TreePath(swingNode.getPath());
        tree.expandPath(path);
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    /**
     * Goes back to the previously shown right-pane model.
     *
     * @return true when a previous model was restored
     */
    public boolean back() {
        if (backStack.isEmpty()) {
            return false;
        }
        container.getRightTree().getTree().setModel(backStack.pop());
        currentStub = null;
        currentTarget = null;
        repaintOverlay();
        return true;
    }

    /**
     * @return the current back stack depth
     */
    public int backStackSize() {
        return backStack.size();
    }

    /**
     * @return the current status label text ("" when none)
     */
    public String getStatusText() {
        return statusLabel != null ? statusLabel.getText() : "";
    }

    /**
     * @return the stub of the last applied sync, or null
     */
    public EditNodeAbstract getCurrentStub() {
        return currentStub;
    }

    /**
     * @return the target of the last applied sync, or null
     */
    public EditNodeAbstract getCurrentTarget() {
        return currentTarget;
    }

    /**
     * Computes the overlay line endpoints (stub bounds in the left tree, target bounds in the
     * right tree) converted into the given host component's coordinates.
     *
     * @param host the overlay host component
     * @return two rectangles (left, right), or null when unavailable
     */
    public Rectangle[] linkLineEndpoints(java.awt.Component host) {
        if (currentStub == null || currentTarget == null) {
            return null;
        }
        final JTree left = container.getLeftTree().getTree();
        final JTree right = container.getRightTree().getTree();
        final Rectangle a = labelBoundsOf(left, currentStub);
        final Rectangle b = labelBoundsOf(right, currentTarget);
        if (a == null || b == null) {
            return null;
        }
        return new Rectangle[]{
            SwingUtilities.convertRectangle(left, a, host),
            SwingUtilities.convertRectangle(right, b, host)
        };
    }

    private static Rectangle labelBoundsOf(JTree tree, EditNodeAbstract node) {
        if (!(tree.getModel() instanceof JackTreeModel model)) {
            return null;
        }
        // a compacted link leaf has no own swing row - the line anchors on its parent property row
        final DefaultMutableTreeNode swingNode = JackTreeModel.swingAnchorOf(model, node);
        if (swingNode == null) {
            return null;
        }
        final TreePath path = new TreePath(swingNode.getPath());
        final Rectangle row = tree.getPathBounds(path);
        if (row == null) {
            return null;
        }
        final javax.swing.tree.TreeCellRenderer renderer = tree.getCellRenderer();
        if (renderer != null) {
            final java.awt.Component c = renderer.getTreeCellRendererComponent(tree, swingNode,
                    tree.isPathSelected(path), tree.isExpanded(path),
                    tree.getModel().isLeaf(swingNode), tree.getRowForPath(path), false);
            final int w = (int) Math.ceil(c.getPreferredSize().getWidth());
            if (w > 0) {
                final int visibleW = tree.getParent() instanceof javax.swing.JViewport vp ? vp.getWidth() : tree.getWidth();
                final int maxW = Math.max(1, visibleW - row.x - 24);
                return new Rectangle(row.x, row.y, Math.min(w, maxW), row.height);
            }
        }
        return row;
    }

    private void repaintOverlay() {
        container.repaintOverlay();
    }

    private EditTree leftEditTree() {
        final JackTreeModel model = container.getLeftTree().getModel();
        return model != null ? model.getEditTree() : null;
    }

    private EditTree treeOfLink(String link, EditNodeAbstract hit, EditTree fallback) {
        try {
            final EditTree main = bundle.getMainTree();
            if (main != null && ownsLink(main, link, hit)) {
                return main;
            }
            for (String synonym : bundle.getSortedSynonyms()) {
                final EditTree t = bundle.findBySynonym(synonym);
                if (t != null && ownsLink(t, link, hit)) {
                    return t;
                }
            }
        } catch (Exception ignored) {
            // closed bundle or cycle - fall through to the fallback
        }
        return fallback;
    }

    /**
     * The enclosing bundle of the left file, opened lazily once: when the left tree's origin file
     * sits in a folder with {@code .woodbundle.json}, the bundle is opened through its declared
     * main and cached for later resolutions. Null when the left file is no bundle file.
     */
    private EditBundle enclosingBundle() {
        if (enclosingBundle != null || bundle != null) {
            return enclosingBundle;
        }
        final EditTree left = leftEditTree();
        final String origin = left != null ? left.getOriginFile() : null;
        if (origin == null) {
            return null;
        }
        try {
            final File folder = new File(origin).getParentFile();
            if (folder == null || !new File(folder, ProjectFileService.BUNDLE_FILE).isFile()) {
                return null;
            }
            final BundleDescriptor descriptor = new ProjectFileService().loadBundleDescriptor(folder);
            if (descriptor == null || descriptor.getMain() == null || descriptor.getMain().isBlank()) {
                return null;
            }
            final File mainFile = new File(folder, descriptor.getMain());
            if (!mainFile.isFile()) {
                return null;
            }
            enclosingBundle = EditBundle.open(mainFile);
            JsonJackTreeCellRenderer.CROSS_LINK_RESOLVER = enclosingBundle::resolveLink;
        } catch (Exception ex) {
            // best effort - an unreadable enclosing bundle just dangles
        }
        return enclosingBundle;
    }

    /** The tree of the bundle that actually owns the resolved link target. */
    private static EditTree treeOwningLink(EditBundle b, String link, EditNodeAbstract hit, EditTree fallback) {
        try {
            final EditTree byProvider = b.findBySynonym(providerOf(link));
            if (byProvider != null && ownsLink(byProvider, link, hit)) {
                return byProvider;
            }
            for (String synonym : b.getSortedSynonyms()) {
                final EditTree t = b.findBySynonym(synonym);
                if (t != null && ownsLink(t, link, hit)) {
                    return t;
                }
            }
        } catch (Exception ignored) {
            // closed bundle or cycle - fall through to the fallback
        }
        return fallback;
    }

    /** Matches a qualified link by its id suffix ({@code ::id}) against the linking set's id map. */
    private static EditNodeAbstract findByIdSuffix(EditLinkingSet set, String link) {
        final int cut = link.indexOf(JsonTerms.COLONCOLON);
        if (cut <= 0) {
            return null;
        }
        final String suffix = link.substring(cut);
        for (var entry : set.getUnmodifiableObjectIdMap().entrySet()) {
            if (entry.getKey().endsWith(suffix)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static boolean ownsLink(EditTree tree, String link, EditNodeAbstract hit) {
        final EditLinkingSet ls = tree.getLinkingSet();
        return ls != null
                && (ls.getUnmodifiableObjectIdMap().get(link) == hit
                || ls.getUnmodifiableLinkMap().get(link) == hit);
    }

    private static String providerOf(String link) {
        final int cut = link.indexOf("::");
        return cut > 0 ? link.substring(0, cut) : null;
    }

    private void setStatus(String text) {
        if (statusLabel != null) {
            statusLabel.setText(text);
        }
    }

    private void clearStatus() {
        setStatus(" ");
    }
}
