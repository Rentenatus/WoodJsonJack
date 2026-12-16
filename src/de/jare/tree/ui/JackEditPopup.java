/* <copyright>
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.clipboard.ClipboardManager;
import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.ParseMode;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.model.JackTreeModel;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_ANNOTATION;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_COPY;
import static de.jare.tree.control.listeners.ContentListener.EDIT_CUT;
import static de.jare.tree.control.listeners.ContentListener.EDIT_DELETE_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE_UNDERNEATH;
import static de.jare.tree.control.listeners.ContentListener.EDIT_RENAME_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_SORT_PREFIX;
import de.jare.tree.control.listeners.ParseModeListener;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.listeners.TreeFocusListener;
import java.awt.Component;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

public class JackEditPopup extends JPopupMenu {

    private final JMenuItem pasteItem;
    private final JMenuItem pasteUnderneathItem;
    private final JMenuItem deleteNodeItem;
    private final JMenuItem cutItem;
    private final JMenu addNodeMenu;
    private final JMenu addAnnotationMenu;
    private final JMenu sortMenu;
    private final JMenuItem addNodeItem;
    private final JMenuItem addAnnotationItem;
    private final JMenuItem renameNodeItem;
    private final JMenuItem diffLeftItem;
    private final JMenuItem diffRightItem;
    private final JMenuItem diffView2Item;
    private final JMenuItem diffView3Item;
    private final JMenuItem diffPickItem;
    private Component lastInvoker;

    /**
     * Selection state of one side (left or right tree of a container). The two sides are kept separate:
     * right-tree clicks do not reach the selection listeners, so a single shared slot would be overwritten by
     * the other side's broadcast events and the popup would mix left and right state.
     */
    private static final class SideState {
        TreeFocusComponent editor;
        de.jare.tree.control.model.JackTreeModel model;
        Object selectedNode;
        boolean rootSelected;
    }

    /**
     * Clears the recorded selection when the editor's model was swapped (model/deps switch in the right pane):
     * the old selected node belongs to a detached edit tree and must not be reused.
     */
    private static void syncModel(SideState st, TreeFocusComponent editor) {
        final de.jare.tree.control.model.JackTreeModel current = editor != null ? editor.getModel() : null;
        if (current != st.model) {
            st.model = current;
            st.selectedNode = null;
            st.rootSelected = false;
        }
    }

    private final SideState leftState = new SideState();
    private final SideState rightState = new SideState();

    /**
     * The component the popup was last shown on (the right-clicked tree). Content commands fired from this popup
     * carry the popup as trigger; controllers use the invoker to decide whether the command targets their tree -
     * right-tree clicks do not change the active editor, so the active-editor check alone would misroute them.
     *
     * @return the invoker component, or null when the popup was never shown
     */
    public Component getLastInvoker() {
        return lastInvoker;
    }
    private final JackMasterControl master;
    // The orator of the master control holds its listeners via weak references
    // only: the fields keep the listeners reachable, otherwise the garbage
    // collector silently deregisters them and the menu state freezes.
    private final TreeFocusListener selectionListener;
    private final ClipboardManager.ClipboardChangeListener clipboardListener;
    private final ParseModeListener parseModeListener;

    public JackEditPopup(JackMasterControl master) {
        this.master = master;
        addNodeMenu = new JMenu("Add Node");
        addAnnotationMenu = new JMenu("Add Annotation");
        sortMenu = new JMenu("Sort");
        // items from the shared factory - the main menu builds the same items via EditMenuItems
        deleteNodeItem = EditMenuItems.deleteNode(master, this);
        renameNodeItem = EditMenuItems.renameNode(master, this);
        addNodeItem = EditMenuItems.addNode(master, this);
        addAnnotationItem = EditMenuItems.addAnnotation(master, this);

        add(addNodeItem);
        add(addNodeMenu);
        add(addAnnotationItem);
        add(addAnnotationMenu);
        add(deleteNodeItem);
        add(renameNodeItem);
        add(sortMenu);

        // Hard mode changes the offers with every selection and mode switch:
        // rebuild the dynamic sub menus each time the popup opens.
        addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                lastInvoker = getInvoker();
                updateMenuEnabledState();
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                // NoOp
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
                // NoOp
            }
        });

        JMenuItem copyItem = EditMenuItems.copy(master, this);
        cutItem = EditMenuItems.cut(master, this);
        pasteItem = EditMenuItems.paste(master, this);
        pasteUnderneathItem = EditMenuItems.pasteUnderneath(master, this);

        addSeparator();
        add(copyItem);
        add(cutItem);
        add(pasteItem);
        add(pasteUnderneathItem);

        // Tree diff (U1/U4, see docs/concepts/TREE_DIFF.md (jsonCasted) in jsonCasted): mark one root as LEFT or RIGHT, then "W2:" / "W3:"
        // open the diff view directly (concept docs/concepts/CONCEPT_TreeDiffView.md) - one entry per pair kind, view first.
        // The precise op list of the open pair is the Report button of the cherry banner; the dialogs have no
        // popup entries of their own anymore.
        addSeparator();
        diffLeftItem = new JMenuItem("Diff: mark as left side");
        diffRightItem = new JMenuItem("Diff: mark as right side");
        diffView2Item = new JMenuItem("W2 (mark a side first)");
        diffView3Item = new JMenuItem("W3 (mark a side first)");
        diffLeftItem.addActionListener(e -> rememberDiffSide(true));
        diffRightItem.addActionListener(e -> rememberDiffSide(false));
        diffView2Item.addActionListener(e -> runDiffView(false));
        diffView3Item.addActionListener(e -> runDiffView(true));
        diffPickItem = new JMenuItem("Diff view: take this change");
        diffPickItem.addActionListener(e -> pickDiffChange());
        add(diffLeftItem);
        add(diffRightItem);
        add(diffView2Item);
        add(diffView3Item);
        add(diffPickItem);

        selectionListener = new TreeFocusListener() {
            @Override
            public void onNodeSelected(DefaultMutableTreeNode node, Object trigger, boolean rootSelected) {
                final TreeFocusComponent editor = trigger instanceof TreeFocusComponent tfc ? tfc : null;
                // only the state of the side that fired is updated - the other side keeps its own state
                final SideState st = stateOf(editor);
                if (editor != null) {
                    st.editor = editor;
                }
                syncModel(st, editor);
                st.selectedNode = node;
                st.rootSelected = rootSelected;
                updateMenuEnabledState();
            }

            @Override
            public void onEditorSelected(TreeFocusComponent editor, Object trigger) {
                final SideState st = stateOf(editor);
                st.editor = editor;
                syncModel(st, editor);
                updateMenuEnabledState(true);
            }
        };
        master.addSelectionListener(8, selectionListener);

        clipboardListener = stashName -> updatePasteEnabled();
        master.getClipboardManager().addClipboardChangeListener(9, clipboardListener);

        // The parse mode may change without a selection change (mode combo): rebuild the menus when it does.
        parseModeListener = (source, newMode) -> updateMenuEnabledState();
        master.addParseModeListener(6, parseModeListener);
    }

    /**
     * Rebuilds the "Sort" sub menu for the selected node (sstnode-konzept.md, @sortableList): one entry per
     * whitelisted comparator name of the selected array property, labelled with its DSL spec. Entries whose name
     * has no declaration on the field stay disabled (the SortableListValidator flags them as model.sortableList).
     * Hard parse only - in soft parse the whitelist is not interpreted. The transient map "by key"
     * sort is exempt: it changes no semantics and is offered in read-only views as well.
     */
    private void populateSortMenu(EditTree editTree, EditNodeAbstract selected, boolean editable) {
        sortMenu.removeAll();
        boolean offered = false;
        // map containers (raw JsonInstance<..> wrapper objects) get a transient "by key" sort - no
        // @sortableList whitelist needed and no semantic change, so it is offered even in read-only
        // views (e.g. a model description file); only the @sortableList sorts below stay edit-only
        boolean mapOffered = false;
        if (selected instanceof de.jare.jsoncasted.editor.core.EditNodeObject mapContainer
                && de.jare.jsoncasted.editor.command.SortNodesCommand.isMapContainer(mapContainer)) {
            final JMenuItem byKey = new JMenuItem("by key (map, transient)");
            byKey.setEnabled(mapContainer.getChildCount() >= 2);
            byKey.addActionListener(e -> master.fireContentCommand(EDIT_SORT_PREFIX + "key", this));
            sortMenu.add(byKey);
            offered = true;
            mapOffered = true;
        }
        if (editable && selected instanceof de.jare.jsoncasted.editor.core.EditNodeProperty prop
                && editTree != null && editTree.getParseMode() == ParseMode.HARD_PARSE
                && editTree.getJsonModelDescriptor() != null) {
            final java.util.List<String> whitelist = prop.getSortableList();
            for (String name : whitelist) {
                final de.jare.jsoncasted.sst.dsl.DslComparatorDef def = prop.getComparatorDefs().stream()
                        .filter(d -> name.equals(d.getName())).findFirst().orElse(null);
                final JMenuItem item = new JMenuItem(def != null
                        ? name + "  (" + def.getSpec() + ")"
                        : name + "  (no declaration on the field)");
                item.setEnabled(def != null);
                item.addActionListener(e -> master.fireContentCommand(EDIT_SORT_PREFIX + name, this));
                sortMenu.add(item);
                offered = true;
            }
        }
        if (!offered) {
            final JMenuItem none = new JMenuItem("no sortable comparators (@sortableList)");
            none.setEnabled(false);
            sortMenu.add(none);
        }
        sortMenu.setEnabled(offered && (editable || mapOffered));
    }

    /**
     * Tells whether the editor is the RIGHT tree of its container (else it counts as left).
     */
    private static boolean isRightSide(TreeFocusComponent editor) {
        if (editor == null || editor.getTree() == null) {
            return false;
        }
        final Object c = javax.swing.SwingUtilities.getAncestorOfClass(
                JackEditTreeContainer.class, editor.getTree());
        return c instanceof JackEditTreeContainer cont && cont.getRightTree() != null
                && cont.getRightTree().getTree() == editor.getTree();
    }

    /**
     * The state slot of the given editor's side (left/right).
     */
    private SideState stateOf(TreeFocusComponent editor) {
        return isRightSide(editor) ? rightState : leftState;
    }

    /**
     * The state slot that currently matters: when the popup is open on a tree, the invoker's side;
     * otherwise the active editor's side.
     */
    private SideState currentState() {
        final TreeFocusComponent invoker = invokerEditor();
        if (invoker != null) {
            return stateOf(invoker);
        }
        return stateOf(master.getActiveEditor() instanceof TreeFocusComponent tfc ? tfc : null);
    }

    private void updateMenuEnabledState() {
        updateMenuEnabledState(currentState().selectedNode != null);
    }

    private void updateMenuEnabledState(boolean nodeExistsFallback) {
        // The popup opens on the clicked tree (lastInvoker): its editor, tree and selection are
        // authoritative. Clicks in the right tree do not reach the selection listeners, so the
        // broadcast state of the OTHER side may be stale - each side keeps its own state slot.
        final SideState st = currentState();
        syncModel(st, st.editor);
        final TreeFocusComponent editor = targetEditor();
        final EditNodeAbstract selected = targetNode();
        final EditTree editTree = targetTree();
        final boolean rootSelected = lastInvoker instanceof JTree ? invokerRootSelected() : st.rootSelected;
        final boolean nodeExists = lastInvoker instanceof JTree ? selected != null : nodeExistsFallback;
        boolean isReadonly = editor == null || editor.isReadonly();
        boolean enableCutDelete = !isReadonly && !rootSelected && nodeExists;
        boolean enableAddRename = !isReadonly && nodeExists;

        final boolean hard = editTree != null && editTree.getParseMode() == ParseMode.HARD_PARSE
                && editTree.getJsonModelDescriptor() != null;
        HardEditMenuBuilder.populateAddNodeMenu(addNodeMenu, master, editTree, selected);
        HardEditMenuBuilder.populateAddAnnotationMenu(addAnnotationMenu, master, editTree, selected);

        deleteNodeItem.setEnabled(enableCutDelete);
        cutItem.setEnabled(enableCutDelete);
        renameNodeItem.setEnabled(enableAddRename);
        // Soft mode offers the generic adds directly, hard mode only the permissible types as sub menu.
        HardEditMenuBuilder.switchModeItems(addNodeItem, addNodeMenu, hard);
        HardEditMenuBuilder.switchModeItems(addAnnotationItem, addAnnotationMenu, hard);
        final boolean parentAnnotation = canParentAnnotation();
        addNodeItem.setEnabled(enableAddRename);
        addAnnotationItem.setEnabled(enableAddRename && parentAnnotation);
        addNodeMenu.setEnabled(enableAddRename && (!hard || HardEditMenuBuilder.hasAddNodeProposals(editTree, selected)));
        addAnnotationMenu.setEnabled(!isReadonly && parentAnnotation
                && (!hard || HardEditMenuBuilder.hasAddAnnotationProposals(editTree, selected)));
        populateSortMenu(editTree, selected, enableAddRename);

        EditMenuEnablementLogger.logAddMenus(master, "edit popup", hard, isReadonly, nodeExists,
                enableAddRename, parentAnnotation, editTree, selected);

        updateDiffItems();

        updatePasteEnabled();
    }

    /**
     * Refreshes the tree diff items. The target comes from the tree the popup opened on (the invoker), not from the
     * broadcast selection: the active editor is usually the left tree of the tab, so a click into the right tree
     * never reaches the selection listeners and the broadcast state stays stale — the diff items would be disabled
     * although the user just clicked a root.
     */
    private void updateDiffItems() {
        final EditNodeAbstract clicked = invokerNode();
        final EditNodeAbstract selected = clicked != null ? clicked : selectedData();
        final boolean atRoot = clicked != null
                ? invokerRootSelected()
                : currentState().rootSelected && selected != null;
        final boolean onFrozenCopy = invokerIsFrozenCopy();
        diffLeftItem.setEnabled(atRoot && !onFrozenCopy);
        diffRightItem.setEnabled(atRoot && !onFrozenCopy);
        diffLeftItem.setText("Diff: mark as left side");
        diffRightItem.setText("Diff: mark as right side");
        diffLeftItem.setToolTipText(onFrozenCopy
                ? "The frozen copy of the diff view cannot be a diff side" : null);
        diffRightItem.setToolTipText(onFrozenCopy
                ? "The frozen copy of the diff view cannot be a diff side" : null);

        final EditNodeAbstract marked = TreeDiffSides.getRemembered();
        final boolean hasMarked = TreeDiffSides.hasRemembered();
        // The pair counterpart: normally the marked side; on the marked side itself the last partner - a diff or
        // view that ran before makes the same pair runnable again from the marked tab too.
        final boolean onMarked = hasMarked && selected == marked;
        final EditNodeAbstract counterpart = onMarked ? TreeDiffSides.getPartner() : marked;
        final boolean ready = hasMarked && atRoot && counterpart != null && !onFrozenCopy;
        final boolean baseReady = ready && threeWayBaseAvailable();
        diffView2Item.setEnabled(ready);
        diffView3Item.setEnabled(baseReady);
        if (!hasMarked) {
            diffView2Item.setText("W2 (mark a side first)");
            diffView3Item.setText("W3 (mark a side first)");
        } else if (counterpart == null) {
            diffView2Item.setText("W2: this is the marked side (run from another tab first)");
            diffView3Item.setText("W3: this is the marked side (run from another tab first)");
        } else {
            // the counterpart's role is the opposite of the marked side's flag
            final String desc = TreeDiffSides.describe(counterpart)
                    + ((TreeDiffSides.isRememberedAsLeft() != onMarked) ? " (as left)" : " (as right)");
            diffView2Item.setText("W2: with " + desc);
            if (!threeWayBaseAvailable()) {
                diffView3Item.setText("W3: with " + desc + " (ours side has no import state)");
            } else {
                diffView3Item.setText("W3: with " + desc);
            }
        }
        updatePickItem();
    }

    /**
     * Refreshes the cherry-pick item of the open diff view (concept docs/concepts/CONCEPT_TreeDiffView.md section 7): enabled on a
     * marked node of the right pane (the frozen theirs copy) when the pick is possible; the tooltip says why not
     * when it is not.
     */
    private void updatePickItem() {
        final DiffViewController controller = invokerDiffController();
        final EditNodeAbstract clicked = invokerNode();
        DiffMark mark = null;
        if (controller != null && clicked != null) {
            mark = controller.getRightMark(clicked);
        }
        final String hint = controller != null ? controller.pickHint(mark) : null;
        final boolean pickable = controller != null && clicked != null && hint == null;
        diffPickItem.setEnabled(pickable);
        diffPickItem.setToolTipText(hint != null ? hint
                : "Apply this theirs change into the ours tree (one undo step)");
        if (mark != null && mark.isRadiating()) {
            diffPickItem.setText("Diff view: take this change (radiating)");
        } else {
            diffPickItem.setText("Diff view: take this change");
        }
    }

    /**
     * Returns the diff view controller of the container the popup was opened in, or null.
     *
     * @return the controller of the invoker's container, or null.
     */
    private DiffViewController invokerDiffController() {
        if (lastInvoker == null) {
            return null;
        }
        final Object ancestor = javax.swing.SwingUtilities.getAncestorOfClass(
                JackEditTreeContainer.class, lastInvoker);
        return ancestor instanceof JackEditTreeContainer container ? container.getDiffController() : null;
    }

    /**
     * Takes the change of the clicked copy node into the ours tree (concept section 7). Radiating picks confirm
     * first - the dependent lookup (R10) is not built, the badge alone must say what radiates.
     */
    private void pickDiffChange() {
        final DiffViewController controller = invokerDiffController();
        final EditNodeAbstract clicked = invokerNode();
        if (controller == null || clicked == null) {
            return;
        }
        final DiffMark mark = controller.getRightMark(clicked);
        if (mark == null || controller.pickHint(mark) != null) {
            return;
        }
        if (mark.isRadiating()) {
            final Window owner = lastInvoker != null
                    ? javax.swing.SwingUtilities.getWindowAncestor(lastInvoker) : null;
            final int answer = JOptionPane.showConfirmDialog(owner,
                    "This change radiates into dependent resources (wood id / link target).\nApply it anyway?",
                    "Radiating change", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.YES_OPTION) {
                return;
            }
        }
        final String result = controller.pick(clicked);
        if (result != null) {
            final Window owner = lastInvoker != null
                    ? javax.swing.SwingUtilities.getWindowAncestor(lastInvoker) : null;
            JOptionPane.showMessageDialog(owner, result, "Diff view: take this change",
                    JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * Tells whether the popup was opened on the frozen copy of an open diff view (the right pane of the ours
     * tab). The copy is a snapshot, not a live tree - it must not become a diff side, its roots would pair a
     * detached state and later degenerate into comparing a tree with its own copy.
     *
     * @return true when the invoker is the frozen theirs copy.
     */
    private boolean invokerIsFrozenCopy() {
        if (lastInvoker == null) {
            return false;
        }
        final Object containerAncestor = javax.swing.SwingUtilities.getAncestorOfClass(
                JackEditTreeContainer.class, lastInvoker);
        if (!(containerAncestor instanceof JackEditTreeContainer container)
                || !container.getDiffController().isOpen()) {
            return false;
        }
        final Object treeAncestor = javax.swing.SwingUtilities.getAncestorOfClass(
                JackEditTree.class, lastInvoker);
        return treeAncestor == container.getRightTree();
    }

    /**
     * Returns the node the popup was opened on, derived from the invoker tree's selection — installOn selects the
     * clicked path before showing the popup, so this is exactly the right-clicked node.
     *
     * @return the clicked node, or null when the invoker is unknown.
     */
    private EditNodeAbstract invokerNode() {
        if (lastInvoker instanceof JTree tree
                && tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof EditNodeAbstract data) {
            return data;
        }
        return null;
    }

    /**
     * Tells whether the node the popup was opened on is the root of its tree.
     *
     * @return true when the clicked node is a root.
     */
    private boolean invokerRootSelected() {
        if (lastInvoker instanceof JTree tree
                && tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode dmtn) {
            return dmtn.getParent() == null;
        }
        return false;
    }

    /**
     * Returns the edit tree of the popup invoker — the tree the user actually clicked, which may differ from the
     * active editor (the left tree of the tab).
     *
     * @return the clicked tree, or null when unknown.
     */
    private EditTree invokerEditTree() {
        final JackTreeModel model = invokerModel();
        return model == null ? null : model.getEditTree();
    }

    /**
     * Returns the tree model of the popup invoker — the merge books its transaction on the clicked tree's history,
     * not on the active editor's.
     *
     * @return the clicked tree model, or null when unknown.
     */
    private JackTreeModel invokerModel() {
        if (lastInvoker == null) {
            return null;
        }
        final java.awt.Container ancestor
                = javax.swing.SwingUtilities.getAncestorOfClass(JackEditTree.class, lastInvoker);
        return ancestor instanceof JackEditTree editor ? editor.getModel() : null;
    }

    /**
     * The editor of the tree the popup opened on; the broadcast selection is only the fallback.
     *
     * @return the invoker's editor, or the last selected editor.
     */
    private TreeFocusComponent invokerEditor() {
        if (lastInvoker == null) {
            return null;
        }
        final Object ancestor = javax.swing.SwingUtilities.getAncestorOfClass(JackEditTree.class, lastInvoker);
        return ancestor instanceof TreeFocusComponent tfc ? tfc : null;
    }

    private TreeFocusComponent targetEditor() {
        final TreeFocusComponent invoker = invokerEditor();
        return invoker != null ? invoker : currentState().editor;
    }

    /**
     * The menu actions act on the tree the popup opened on; the broadcast state is only the fallback.
     *
     * @return the clicked node, or the last selected node.
     */
    private EditNodeAbstract targetNode() {
        final EditNodeAbstract clicked = invokerNode();
        return clicked != null ? clicked : selectedData();
    }

    /**
     * The edit data of the current side's last selected node (the side the popup acts on).
     */
    private EditNodeAbstract selectedData() {
        final Object node = currentState().selectedNode;
        if (node instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof EditNodeAbstract data) {
            return data;
        }
        return null;
    }

    /**
     * The menu actions act on the tree the popup opened on; the broadcast state is only the fallback.
     *
     * @return the clicked tree, or the active editor's tree.
     */
    private EditTree targetTree() {
        final EditTree clickedTree = invokerEditTree();
        if (clickedTree != null) {
            return clickedTree;
        }
        final TreeFocusComponent editor = targetEditor();
        return editor != null && editor.getModel() != null ? editor.getModel().getEditTree() : null;
    }

    /**
     * The diff actions act on the tree the popup opened on; the broadcast state is only the fallback.
     *
     * @return the clicked node, or the last selected node.
     */
    private EditNodeAbstract diffTargetNode() {
        return targetNode();
    }

    /**
     * The diff actions act on the tree the popup opened on; the broadcast state is only the fallback.
     *
     * @return the clicked tree, or the active editor's tree.
     */
    private EditTree diffTargetTree() {
        return targetTree();
    }

    /**
     * Marks the selected root as one diff side, replacing any previously marked side.
     *
     * @param asLeft true for the LEFT flag (the ours role), false for the RIGHT flag (the theirs role)
     */
    private void rememberDiffSide(boolean asLeft) {
        final EditNodeAbstract selected = diffTargetNode();
        if (selected == null) {
            return;
        }
        TreeDiffSides.remember(selected, invokerModel(), asLeft);
        updateMenuEnabledState();
    }

    /**
     * Returns the pair root of the clicked root: the clicked root itself, or — when the popup opened on the marked
     * root — the marked side's last partner (the same pair again, runnable from the marked tab too). Null when the
     * pair does not exist.
     *
     * @return the pair root, or null.
     */
    private EditNodeAbstract pairRoot() {
        final EditNodeAbstract marked = TreeDiffSides.getRemembered();
        final EditNodeAbstract current = diffTargetNode();
        if (marked == null || current == null) {
            return null;
        }
        return current == marked ? TreeDiffSides.getPartner() : current;
    }

    /**
     * Returns the ours tree of the pair (the LEFT role): the marked side's tree when the flag is LEFT, else
     * the counterpart's tree — the clicked tab normally, the last partner on the marked tab itself.
     *
     * @return the ours tree, or null when the pair does not exist.
     */
    private EditTree threeWayOursTree() {
        final EditNodeAbstract marked = TreeDiffSides.getRemembered();
        final EditNodeAbstract clicked = diffTargetNode();
        if (marked == null || clicked == null) {
            return null;
        }
        if (TreeDiffSides.isRememberedAsLeft()) {
            return TreeDiffSides.getRememberedTree();
        }
        return clicked == marked ? TreeDiffSides.getPartnerTree() : diffTargetTree();
    }

    /**
     * Opens the tree diff view (concept docs/concepts/CONCEPT_TreeDiffView.md): the view opens in the ours tab, the right pane of
     * that tab freezes theirs as a deep copy and both panes carry marks. The roles follow the flag: the LEFT flag is
     * ours, the RIGHT flag freezes as theirs.
     *
     * @param threeWay true for the W3 view (merge plan marks, cherry-pickable), false for W2 (comparison marks).
     */
    private void runDiffView(boolean threeWay) {
        final EditNodeAbstract marked = TreeDiffSides.getRemembered();
        final EditNodeAbstract clicked = diffTargetNode();
        final EditNodeAbstract other = pairRoot();
        if (marked == null || clicked == null || other == null) {
            return;
        }
        if (threeWay && !threeWayBaseAvailable()) {
            return;
        }
        final EditTree oursTree = threeWayOursTree();
        final EditNodeAbstract theirsRoot = TreeDiffSides.isRememberedAsLeft() ? other : marked;
        if (oursTree == null || oursTree.getRoot() == null || lastInvoker == null) {
            return;
        }
        if (clicked != marked) {
            TreeDiffSides.rememberPartner(clicked, invokerModel());
        }
        final JackEditTreeContainer oursContainer
                = DiffViewController.findOursContainer(oursTree.getRoot(), lastInvoker);
        if (oursContainer == null) {
            return;
        }
        // phase 10 (concept docs/concepts/CONCEPT_ProjectView.md, question 10): a cross-world pair (the theirs
        // side is a stand of a foreign identity world - an isolated source, an old version) picks
        // through the identity translation: synonym check, conflict check, fresh ids. A
        // same-world pair picks verbatim as before.
        final de.jare.jsoncasted.editor.core.EditTree theirsTree = theirsRoot == marked
                ? TreeDiffSides.getRememberedTree()
                : invokerModel() != null ? invokerModel().getEditTree() : null;
        de.jare.jsoncasted.editor.merge.PickIdentityTranslation pickTranslation = null;
        if (theirsTree != null) {
            final java.awt.Window ancestor = javax.swing.SwingUtilities.getWindowAncestor(lastInvoker);
            if (ancestor instanceof WoodWindow woodWindow) {
                try {
                    pickTranslation = DiffViewController.crossWorldTranslationOf(
                            woodWindow, oursTree, theirsTree);
                } catch (de.jare.jsoncasted.io.JsonParseException ex) {
                    // the pair itself stays usable; a pick then runs unexplained verbatim - the
                    // refusal case below is the safer failure mode and this path does not happen
                    // on readable sessions
                    pickTranslation = null;
                }
            }
        }
        DiffViewController.showContainerTab(oursContainer);
        oursContainer.getDiffController().open(oursTree, theirsRoot,
                threeWay ? DiffViewController.Kind.W3 : DiffViewController.Kind.W2, pickTranslation);
    }

    /**
     * Tells whether the 3-way diff can run: the ours side (the LEFT role) must carry an import state as base.
     *
     * @return true when the base is available
     */
    private boolean threeWayBaseAvailable() {
        final EditTree oursTree = threeWayOursTree();
        return oursTree != null && oursTree.hasBaseSnapshot();
    }

    /**
     * Checks whether the currently selected node can parent an annotation (owning object or field property).
     *
     * @return true when an annotation may be added to the selection
     */
    private boolean canParentAnnotation() {
        final EditNodeAbstract selected = targetNode();
        return selected != null && selected.canBeParentOfAnnotation();
    }

    private void updatePasteEnabled() {
        final TreeFocusComponent editor = targetEditor();
        boolean isReadonly = editor != null && editor.isReadonly();
        if (isReadonly) {
            pasteItem.setEnabled(false);
            pasteUnderneathItem.setEnabled(false);
            return;
        }

        boolean canPaste = false;
        boolean canPasteUnderneath = false;
        final EditNodeAbstract target = targetNode();
        if (target != null) {
            canPaste = master.getClipboardManager().canPasteTo(target);
            // For paste underneath, check if parent exists and can accept paste
            if (target.getParent() instanceof EditNode parentData) {
                canPasteUnderneath = master.getClipboardManager().canPasteTo(parentData);
            }
        }
        pasteItem.setEnabled(canPaste);
        pasteUnderneathItem.setEnabled(canPasteUnderneath);
    }

    /**
     * Helper method to register the popup on a JTree.
     *
     * @param tree
     * @param popup
     */
    public static void installOn(JTree tree, JackEditPopup popup) {

        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                handlePopupTrigger(event);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                handlePopupTrigger(event);
            }

            private void handlePopupTrigger(MouseEvent event) {
                if (!event.isPopupTrigger()) {
                    return;
                }
                int x = event.getX();
                int y = event.getY();
                JTree tree = (JTree) event.getSource();
                TreePath path = tree.getPathForLocation(x, y);
                if (path == null) {
                    return;
                }

                TreePath[] selectedPaths = tree.getSelectionPaths();
                boolean alreadySelected = false;
                if (selectedPaths != null) {
                    for (TreePath selPath : selectedPaths) {
                        if (selPath.equals(path)) {
                            alreadySelected = true;
                            break;
                        }
                    }
                }

                // only when the clicked node is NOT yet selected,
                // we make a single selection – otherwise the multi selection is preserved.
                if (!alreadySelected) {
                    tree.setSelectionPath(path);
                }

                // show the popup 
                popup.show(tree, x, y);
            }
        });
    }

}
