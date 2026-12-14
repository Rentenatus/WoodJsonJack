/*
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.clipboard.ClipboardManager;
import de.jare.jsoncasted.editor.clipboard.ClipboardStash;
import de.jare.jsoncasted.editor.command.AddNodeCommand;
import de.jare.jsoncasted.editor.command.CopyToStashCommand;
import de.jare.jsoncasted.editor.command.CutToStashCommand;
import de.jare.jsoncasted.editor.command.DeleteNodeCommand;
import de.jare.jsoncasted.editor.command.EditCommand;
import de.jare.jsoncasted.editor.command.PasteFromStashCommand;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeAnnotation;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.HardPasteProbe;
import de.jare.jsoncasted.editor.core.ParseMode;
import de.jare.tree.control.JackMasterControl;

import javax.swing.JOptionPane;
import javax.swing.JTree;
import javax.swing.UIManager;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_ANNOTATION;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_PREPARED;
import static de.jare.tree.control.listeners.ContentListener.EDIT_COPY;
import static de.jare.tree.control.listeners.ContentListener.EDIT_CUT;
import static de.jare.tree.control.listeners.ContentListener.EDIT_DELETE_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE_UNDERNEATH;
import static de.jare.tree.control.listeners.ContentListener.EDIT_RENAME_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_SORT_PREFIX;

/**
 * Executes the content commands (add/delete/rename/copy/cut/paste/sort) for one {@link JackEditTree}. The tree's
 * {@code ContentListener} only routes the command id here, so the command logic lives in one testable place instead
 * of as private methods of the view. All commands run through the master's undo manager, so undo/redo, selection and
 * the synchronous hard parse behave identically for menu, popup and keyboard triggers.
 */
public class EditCommandController {

    private final JackEditTree tree;

    public EditCommandController(JackEditTree tree) {
        this.tree = tree;
    }

    /**
     * Routes one content command id to the matching edit operation. Ignores commands while another editor is
     * active.
     *
     * @param commandId the command id, see {@code ContentListener.EDIT_*}
     * @param trigger the command trigger, carries the prepared node for {@code EDIT_ADD_PREPARED}
     */
    public void onCommand(String commandId, Object trigger) {
        final JackMasterControl master = tree.getJackMaster();
        // A command fired from a popup targets exactly the popup's invoker tree: right-tree clicks do not change
        // the active editor, so routing by the active editor alone would send right-pane commands (copy, sort) to
        // the left tree. Non-popup triggers (main menu) keep the active-editor routing.
        if (trigger instanceof JackEditPopup popup) {
            if (popup.getLastInvoker() != tree.getTree()) {
                return;
            }
        } else if (master != null && master.getActiveEditor() != tree) {
            return;
        }
        switch (commandId) {
            case EDIT_ADD_NODE -> addNode();
            case EDIT_ADD_ANNOTATION -> addAnnotation();
            case EDIT_ADD_PREPARED -> addPreparedNode(trigger);
            case EDIT_DELETE_NODE -> deleteNode();
            case EDIT_RENAME_NODE -> renameNode();
            case EDIT_COPY -> copySelection(false);
            case EDIT_CUT -> copySelection(true);
            case EDIT_PASTE -> pasteClipboard();
            case EDIT_PASTE_UNDERNEATH -> pasteClipboardUnderneath();
            default -> {
                if (commandId.startsWith(EDIT_SORT_PREFIX)) {
                    sortBy(commandId.substring(EDIT_SORT_PREFIX.length()));
                }
            }
        }
    }

    /**
     * Sorts the children of the selected array property by the named whitelisted comparator
     * ({@code @sortableList:<field>}, sstnode-konzept.md): the name resolves against the field's comparator
     * declarations, the spec is parsed on use ({@code DslComparatorDef.toComparator()}) and the sort runs as one
     * undoable {@link de.jare.jsoncasted.editor.command.SortNodesCommand} via the undo manager.
     *
     * @param comparatorName the whitelist name, e.g. {@code "byAge"}
     */
    /**
     * Executes a command on THIS tree's history. The undo manager keys its histories by the edit tree (which it
     * holds strongly anyway); the swing model is only weakly referenced and serves just the broadcast. The manager
     * is ensured via the model so the broadcast can route back to this tree's listeners.
     */
    private de.jare.jsoncasted.editor.command.CommandResult exec(EditCommand command) {
        final de.jare.tree.control.model.JackTreeModel model = tree.getModel();
        final JackMasterControl m = tree.getJackMaster();
        m.getUndoManager().getManagerFor(model);
        return m.getUndoManager().executeCommand(command, model.getEditTree());
    }

    public void sortBy(String comparatorName) {
        final JackMasterControl master = tree.getJackMaster();
        if (master == null || comparatorName == null || comparatorName.isBlank()) {
            return;
        }
        // read-only trees still allow the transient map "by key" sort (no semantic change);
        // the @sortableList whitelist sorts stay edit-only
        if (tree.isReadonly() && !"key".equals(comparatorName)) {
            return;
        }
        final JTree jtree = tree.getTree();
        final TreePath path = jtree.getSelectionPath();
        if (path == null) {
            return;
        }
        final Object uo = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        final EditTree editTree = tree.getModel() != null ? tree.getModel().getEditTree() : null;
        if (editTree == null) {
            return;
        }
        // transient map key sort: map container selected, comparator is simply by key
        if ("key".equals(comparatorName) && uo instanceof EditNodeObject mapObj
                && de.jare.jsoncasted.editor.command.SortNodesCommand.isMapContainer(mapObj)) {
            final de.jare.jsoncasted.editor.command.SortNodesCommand mapCmd =
                    new de.jare.jsoncasted.editor.command.SortNodesCommand(mapObj,
                            de.jare.jsoncasted.sst.impl.ByName.ascending(), "key");
            if (mapCmd.check(editTree).isAllowed()) {
                exec(mapCmd);
            }
            return;
        }
        if (!(uo instanceof EditNodeProperty prop)) {
            return;
        }
        final de.jare.jsoncasted.sst.dsl.DslComparatorDef def = prop.getComparatorDefs().stream()
                .filter(d -> comparatorName.equals(d.getName())).findFirst().orElse(null);
        if (def == null) {
            return; // not declared on the field - the validator flags it as model.sortableList
        }
        final de.jare.jsoncasted.editor.command.SortNodesCommand command =
                new de.jare.jsoncasted.editor.command.SortNodesCommand(prop, def.toComparator(), comparatorName);
        if (command.check(editTree).isAllowed()) {
            exec(command);
        }
    }

    private void addNode() {
        if (tree.isReadonly()) {
            return;
        }
        final JTree jtree = tree.getTree();
        TreePath path = jtree.getSelectionPath();
        if (path == null) {
            return;
        }
        DefaultMutableTreeNode selected = (DefaultMutableTreeNode) path.getLastPathComponent();
        Object uo = selected.getUserObject();
        if (!(uo instanceof EditNodeAbstract selectedData)) {
            return; // Secure
        }

        EditNodeAbstract newNode = selectedData.createChild("new");
        AddNodeCommand command = new AddNodeCommand(selectedData, newNode);

        final JackMasterControl master = tree.getJackMaster();
        if (master != null) {
            exec(command);
        }
    }

    /**
     * Adds a new annotation to the selected node. The default name is doc: the basic model declares doc:* on every
     * type, so the fresh annotation binds OKAY immediately instead of arriving as a tolerated free annotation. Under a
     * field property the annotation anchors at the field (composite), under an object at the object level.
     */
    private void addAnnotation() {
        if (tree.isReadonly()) {
            return;
        }
        final JTree jtree = tree.getTree();
        TreePath path = jtree.getSelectionPath();
        if (path == null) {
            return;
        }
        DefaultMutableTreeNode selected = (DefaultMutableTreeNode) path.getLastPathComponent();
        Object uo = selected.getUserObject();
        if (!(uo instanceof EditNodeAbstract selectedData)) {
            return; // Secure
        }
        if (!selectedData.canBeParentOfAnnotation()) {
            return; // Secure
        }

        EditNodeAnnotation newAnnotation = new EditNodeAnnotation("doc");
        AddNodeCommand command = new AddNodeCommand(selectedData, newAnnotation);

        final JackMasterControl master = tree.getJackMaster();
        if (master != null) {
            exec(command);
        }
    }

    /**
     * Adds a prepared node to the selected node (hard edit menu): the model has built a typed child, the add
     * itself runs through the regular AddNodeCommand, so undo, redo, selection and the synchronous hard parse
     * behave like any add.
     *
     * @param trigger the prepared child node carried by the command trigger
     */
    private void addPreparedNode(Object trigger) {
        if (tree.isReadonly()) {
            return;
        }
        if (!(trigger instanceof EditNodeAbstract prepared)) {
            return; // Secure
        }
        final JTree jtree = tree.getTree();
        TreePath path = jtree.getSelectionPath();
        if (path == null) {
            return;
        }
        DefaultMutableTreeNode selected = (DefaultMutableTreeNode) path.getLastPathComponent();
        Object uo = selected.getUserObject();
        if (!(uo instanceof EditNodeAbstract selectedData)) {
            return; // Secure
        }

        AddNodeCommand command = new AddNodeCommand(selectedData, prepared);

        final JackMasterControl master = tree.getJackMaster();
        if (master != null) {
            exec(command);
        }
    }

    private void deleteNode() {
        if (tree.isReadonly()) {
            return;
        }
        final JTree jtree = tree.getTree();
        TreePath[] paths = jtree.getSelectionPaths();
        if (paths == null || paths.length == 0) {
            return;
        }

        EditNodeAbstract[] nodesToDelete = new EditNodeAbstract[paths.length];
        int validCount = 0;

        for (TreePath path : paths) {
            DefaultMutableTreeNode treeNode = (DefaultMutableTreeNode) path.getLastPathComponent();
            Object uo = treeNode.getUserObject();
            if (uo instanceof EditNodeAbstract editNode) {
                if (editNode.getParent() == null) {
                    continue; // Cannot delete root node
                }
                nodesToDelete[validCount++] = editNode;
            }
        }

        if (validCount == 0) {
            return;
        }

        if (validCount < nodesToDelete.length) {
            nodesToDelete = Arrays.copyOf(nodesToDelete, validCount);
        }

        DeleteNodeCommand command = new DeleteNodeCommand(nodesToDelete);
        final JackMasterControl master = tree.getJackMaster();
        if (master != null) {
            exec(command);
        }
    }

    private void renameNode() {
        if (tree.isReadonly()) {
            return;
        }
        final JTree jtree = tree.getTree();
        TreePath path = jtree.getSelectionPath();
        if (path != null) {
            jtree.startEditingAtPath(path);
        }
    }

    private void copySelection(boolean cut) {
        if (tree.isReadonly() && cut) {
            return;
        }
        final JTree jtree = tree.getTree();
        final JackMasterControl master = tree.getJackMaster();
        TreePath[] paths = jtree.getSelectionPaths();
        if (paths == null || paths.length == 0 || master == null) {
            return;
        }

        // Extract EditNode IDs from selected tree paths
        EditNodeAbstract[] nodes = new EditNodeAbstract[paths.length];
        for (int i = 0; i < paths.length; i++) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) paths[i].getLastPathComponent();
            Object uo = node.getUserObject();
            if (uo instanceof EditNodeAbstract editNode) {
                nodes[i] = editNode;
            } else {
                // Cannot copy non-EditNode objects
                return;
            }
        }

        ClipboardManager clipboardManager = master.getClipboardManager();
        String stashName = clipboardManager.getActiveStashName();

        // save the expansion states of the selected nodes
        Set<Long> expandedNodeIds = saveExpandedNodeIdsForPaths(jtree, paths);

        EditCommand command;
        if (cut) {
            command = new CutToStashCommand(
                    clipboardManager,
                    stashName,
                    nodes
            );
        } else {
            command = new CopyToStashCommand(
                    clipboardManager,
                    stashName,
                    nodes
            );
        }

        exec(command);

        // store the expansion states in the stash
        ClipboardStash stash = clipboardManager.getStash(stashName);
        if (stash != null && expandedNodeIds != null && !expandedNodeIds.isEmpty()) {
            stash.setExpandedNodeIds(expandedNodeIds);
        }
    }

    /**
     * Saves the expansion states for the given paths. Only nodes whose path is actually expanded are
     * stored.
     *
     * @param jtree the tree to query expansion from
     * @param paths the TreePath array
     * @return set of the expanded node ids
     */
    private Set<Long> saveExpandedNodeIdsForPaths(JTree jtree, TreePath[] paths) {
        Set<Long> expandedIds = new HashSet<>();
        for (TreePath path : paths) {
            collectExpandedNodeIds(jtree, path, expandedIds);
        }
        return expandedIds;
    }

    /**
     * Recursively collects all expanded nodes below a path. Only nodes whose path is expanded are added to the
     * list.
     */
    private void collectExpandedNodeIds(JTree jtree, TreePath path, Set<Long> expandedIds) {
        if (path == null) {
            return;
        }

        DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();

        // only add when this path is expanded
        if (jtree.isExpanded(path)) {
            Object uo = node.getUserObject();
            if (uo instanceof EditNodeAbstract editNode) {
                expandedIds.add(editNode.getEditId());
            }

            // walk all children recursively
            for (int i = 0; i < node.getChildCount(); i++) {
                DefaultMutableTreeNode child = (DefaultMutableTreeNode) node.getChildAt(i);
                TreePath childPath = path.pathByAddingChild(child);
                collectExpandedNodeIds(jtree, childPath, expandedIds);
            }
        }
    }

    private void pasteClipboard() {
        if (tree.isReadonly()) {
            return;
        }
        final JackMasterControl master = tree.getJackMaster();
        if (master == null) {
            return;
        }

        final JTree jtree = tree.getTree();
        TreePath path = jtree.getSelectionPath();
        if (path == null) {
            return;
        }

        DefaultMutableTreeNode target = (DefaultMutableTreeNode) path.getLastPathComponent();
        Object targetUo = target.getUserObject();
        if (!(targetUo instanceof EditNodeAbstract targetData)) {
            return;
        }

        ClipboardManager clipboardManager = master.getClipboardManager();

        // Use the currently active stash from ClipboardManager
        String stashName = clipboardManager.getActiveStashName();

        // Check if there's content in the active stash
        ClipboardStash stash = clipboardManager.getStash(stashName);
        if (stash == null || stash.isEmpty()) {
            UIManager.getLookAndFeel().provideErrorFeedback(jtree);
            return;
        }

        if (!probeHardPasteOrSwitch(clipboardManager, stashName, targetData)) {
            return; // dry run failed and the user cancelled
        }

        // Create and execute paste command
        PasteFromStashCommand command = new PasteFromStashCommand(
                clipboardManager,
                stashName,
                targetData
        );

        exec(command);

        // Select the pasted nodes - fire selection to update properties
        if (master.getActiveEditor() == tree) {
            DefaultMutableTreeNode sel = (DefaultMutableTreeNode) jtree.getLastSelectedPathComponent();
            master.fireSelection(sel, tree, false);
        }
    }

    private void pasteClipboardUnderneath() {
        if (tree.isReadonly()) {
            return;
        }
        final JackMasterControl master = tree.getJackMaster();
        if (master == null) {
            return;
        }

        final JTree jtree = tree.getTree();
        TreePath path = jtree.getSelectionPath();
        if (path == null) {
            return;
        }

        DefaultMutableTreeNode selectedNode = (DefaultMutableTreeNode) path.getLastPathComponent();
        Object selectedUo = selectedNode.getUserObject();
        if (!(selectedUo instanceof EditNodeAbstract selectedData)) {
            return;
        }

        // Get parent of selected node
        DefaultMutableTreeNode parentTreeNode = (DefaultMutableTreeNode) selectedNode.getParent();
        if (parentTreeNode == null) {
            // Cannot paste underneath root
            UIManager.getLookAndFeel().provideErrorFeedback(jtree);
            return;
        }

        Object parentUo = parentTreeNode.getUserObject();
        if (!(parentUo instanceof EditNodeAbstract parentData)) {
            return;
        }

        ClipboardManager clipboardManager = master.getClipboardManager();

        // Use the currently active stash from ClipboardManager
        String stashName = clipboardManager.getActiveStashName();

        // Check if there's content in the active stash
        ClipboardStash stash = clipboardManager.getStash(stashName);
        if (stash == null || stash.isEmpty()) {
            UIManager.getLookAndFeel().provideErrorFeedback(jtree);
            return;
        }

        if (!probeHardPasteOrSwitch(clipboardManager, stashName, parentData)) {
            return; // dry run failed and the user cancelled
        }

        // Get index of selected node in parent
        int selectedIndex = parentTreeNode.getIndex(selectedNode);
        int targetIndex = selectedIndex + 1;

        // Create and execute paste command with parent and index
        PasteFromStashCommand command = new PasteFromStashCommand(
                clipboardManager,
                stashName,
                parentData,
                targetIndex
        );

        exec(command);

        // Select the pasted nodes - fire selection to update properties
        if (master.getActiveEditor() == tree) {
            DefaultMutableTreeNode sel = (DefaultMutableTreeNode) jtree.getLastSelectedPathComponent();
            master.fireSelection(sel, tree, false);
        }
    }

    /**
     * Hard parse dry run before a paste (parse mode concept, section 6.4): the clipboard content is cloned into
     * the air, parsed against the target anchor without docking, and the result decides - fitting content pastes
     * green (the regular paste command re-confirms it synchronously), unfitting content offers the switch to
     * soft parse. Cancel leaves the tree untouched: the clone was never docked, nothing happened. In soft mode
     * there is nothing to decide: paste stays blind and tolerant.
     *
     * @param clipboardManager the clipboard manager
     * @param stashName the active stash name
     * @param targetData the paste target anchor
     * @return true when the paste may proceed
     */
    private boolean probeHardPasteOrSwitch(ClipboardManager clipboardManager, String stashName,
            EditNodeAbstract targetData) {
        final EditTree editTree = tree.getModel().getEditTree();
        if (editTree == null || editTree.getParseMode() != ParseMode.HARD_PARSE
                || editTree.getJsonModelDescriptor() == null) {
            return true;
        }
        final EditNodeAbstract[] candidates = clipboardManager.getStash(stashName).getNodes();
        final HardPasteProbe.Result probe = HardPasteProbe.probe(editTree, targetData, candidates);
        if (probe.fits()) {
            return true;
        }
        final int answer = JOptionPane.showOptionDialog(tree,
                "<html>The clipboard content does not fit here: " + probe.getProblem()
                + "<br>Switch to soft parse?</html>",
                "Hard parse state",
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null,
                new Object[]{"Switch to soft parse", "Cancel"}, "Cancel");
        if (answer != 0) {
            return false;
        }
        editTree.setParseMode(ParseMode.SOFT_PARSE);
        tree.getParseModeBox().setSelectedItem(ParseMode.SOFT_PARSE);
        final JackMasterControl master = tree.getJackMaster();
        if (master != null) {
            master.fireParseModeChanged(tree, ParseMode.SOFT_PARSE);
        }
        return true;
    }
}
