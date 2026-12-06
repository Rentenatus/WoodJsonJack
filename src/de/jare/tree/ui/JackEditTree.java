/* <copyright>
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.clipboard.ClipboardManager;
import de.jare.jsoncasted.editor.clipboard.ClipboardStash;
import de.jare.jsoncasted.editor.command.AddNodeCommand;
import de.jare.jsoncasted.editor.command.CommandResult;
import de.jare.jsoncasted.editor.command.CopyToStashCommand;
import de.jare.jsoncasted.editor.command.CutToStashCommand;
import de.jare.jsoncasted.editor.command.DeleteNodeCommand;
import de.jare.jsoncasted.editor.command.EditCommand;
import de.jare.jsoncasted.editor.command.JackUpdateAction;
import static de.jare.jsoncasted.editor.command.JackUpdateAction.REBUILD_AFFECTED;
import static de.jare.jsoncasted.editor.command.JackUpdateAction.SELECT_ADDED;
import static de.jare.jsoncasted.editor.command.JackUpdateAction.SELECT_UPDATED;
import de.jare.jsoncasted.editor.command.PasteFromStashCommand;
import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeAnnotation;
import de.jare.jsoncasted.editor.core.HardPasteProbe;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditStatus;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.ParseMode;
import de.jare.jsoncasted.editor.core.ParseState;
import static de.jare.jsoncasted.lang.JsonTerms.THIS_SYNONYM;
import de.jare.jsoncasted.model.descriptor.JsonModelDescriptor;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.JackUndoManager;
import de.jare.tree.control.listeners.ContentListener;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE_UNDERNEATH;
import de.jare.tree.control.listeners.FocusListener;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.listeners.TreeFocusListener;
import de.jare.tree.control.listeners.UndoRedoListener;
import de.jare.tree.control.model.JackTreeModel;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.tree.*;

public class JackEditTree extends JPanel implements TreeFocusComponent {

    private final JackMasterControl master;
    private final JTree jtree;
    private final JPanel headerPanel;
    private final JLabel resourceLabel;
    private final JComboBox<ParseMode> parseModeBox;
    private final JCheckBox linkCheckBox;
    private final JCheckBox diffCheckBox;

    private Map<EditNodeAbstract, DiffMark> diffMarks;

    private final TreeFocusListenerImpl treeFocusListener;
    private final ContentListenerImpl contentListener;
    private final FocusListenerImpl focusListener;
    private final UndoRedoListenerImpl undoRedoListener;

    private boolean readonly = false;
    private JackTreeNodeTransferHandler transferHandler;

    private Timer parseRefreshTimer;
    private final Map<Long, ParseState> lastParseStates = new HashMap<>();
    private final Map<Long, String> lastProblemSignatures = new HashMap<>();

    public JackEditTree(String rootName, String... propNames) {
        this(null, rootName, propNames);
    }

    public JackEditTree(JackMasterControl master, String rootName, String... propNames) {
        this.master = master;

        // header panel for labels and icons
        headerPanel = new JPanel();
        headerPanel.setLayout(new BorderLayout());

        // left panel for the label
        JPanel leftPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        headerPanel.add(leftPanel, BorderLayout.WEST);

        // right panel for the checkbox
        JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        headerPanel.add(rightPanel, BorderLayout.EAST);

        // label for resource info
        resourceLabel = new JLabel("this; no model");
        leftPanel.add(resourceLabel);

        // combo for the parse mode
        parseModeBox = new JComboBox<>(ParseMode.values());
        parseModeBox.setSelectedItem(ParseMode.WITHOUT_SEMANTICS);
        parseModeBox.setEnabled(false);
        parseModeBox.addActionListener(e -> onParseModeSelected());
        leftPanel.add(parseModeBox);

        // checkbox for the link view
        linkCheckBox = new JCheckBox();
        linkCheckBox.setSelectedIcon(new ImageIcon(getClass().getResource("/icons/link_view.png")));
        linkCheckBox.setIcon(new ImageIcon(getClass().getResource("/icons/no_link.png")));
        rightPanel.add(linkCheckBox);

        // checkbox for the diff view mode of the container's right pane (concept docs/koncepts/CONCEPT_TreeDiffView.md)
        diffCheckBox = new JCheckBox("Diff");
        diffCheckBox.setToolTipText("Show the tree diff view in this tab (mark a side in the root popup first)");
        rightPanel.add(diffCheckBox);

        // JTree initialisieren 
        final JackTreeModel jackTreeModel = new JackTreeModel(rootName);
        jtree = new JTree(jackTreeModel);
        jtree.setShowsRootHandles(true);
        jtree.setCellRenderer(new JsonJackTreeCellRenderer());
        jtree.setEditable(true);
        final JackUndoManager undoMan = master != null ? master.getUndoManager() : null;
        jtree.setCellEditor(new JsonJackTreeCellEditor(undoMan,
                master != null ? master.getFastLog() : null));

        // selection listener for the tree
        jtree.addTreeSelectionListener(e -> {
            if (master != null && master.getActiveEditor() == JackEditTree.this) {
                DefaultMutableTreeNode node
                        = (DefaultMutableTreeNode) jtree.getLastSelectedPathComponent();
                boolean rootSelected = node != null && node.getParent() == null;
                master.fireSelection(node, this, rootSelected);
            }
        });

        jtree.setDragEnabled(true);
        jtree.setDropMode(DropMode.ON_OR_INSERT);
        if (undoMan != null) {
            JackTreeNodeTransferHandler transferHandler = new JackTreeNodeTransferHandler(undoMan);
            jtree.setTransferHandler(transferHandler);
            this.transferHandler = transferHandler;
        }
        jtree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);

        // layout for the JPanel
        setLayout(new BorderLayout());
        add(headerPanel, BorderLayout.NORTH);
        add(new JScrollPane(jtree), BorderLayout.CENTER);

        // root node and optional demo properties
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) jtree.getModel().getRoot();
        for (String propName : propNames) {
            EditNodeAbstract childData = jackTreeModel.getEditTree().addNewChild(
                    ((EditNodeAbstract) root.getUserObject()),
                    propName, false
            );
            ((EditNodeProperty) childData).setValue("Value of " + propName);
            root.add(new DefaultMutableTreeNode(childData));
        }

        // Initialize listener implementations
        treeFocusListener = new TreeFocusListenerImpl();
        contentListener = new ContentListenerImpl();
        focusListener = new FocusListenerImpl();
        undoRedoListener = new UndoRedoListenerImpl();

        if (master != null) {
            master.addSelectionListener(1, treeFocusListener);
            master.addContentListener(1, contentListener);
            master.addFocusListener(1, focusListener);
            master.addUndoRedoListener(8, undoRedoListener);
        }

        // timer for parse state refresh (polls the background parser every 200 ms)
        parseRefreshTimer = new Timer(200, e -> refreshParseStates());
        parseRefreshTimer.start();

        refreshResourceInfo();
    }

    // ========== TreeFocusListener Implementation ==========
    private class TreeFocusListenerImpl implements TreeFocusListener {

        @Override
        public void onNodeSelected(DefaultMutableTreeNode node, Object trigger, boolean rootSelected) {
            // only react when this editor is currently active
            if (master != null && master.getActiveEditor() != JackEditTree.this) {
                return;
            }

            DefaultTreeModel model = (DefaultTreeModel) jtree.getModel();
            DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();

            TreePath path = findPath(root, node);
            if (path != null) {
                jtree.scrollPathToVisible(path);
                if (trigger == JackEditTree.this) {
                    return; // Selbst ausgeloest
                }
                jtree.setSelectionPath(path);
            }
        }

        @Override
        public void onEditorSelected(TreeFocusComponent editor, Object trigger) {
            if (master == null || editor != JackEditTree.this) {
                return;
            }
            TreePath path = jtree.getSelectionPath();
            final Object lastComponent = path == null ? null : path.getLastPathComponent();
            master.fireSelection((DefaultMutableTreeNode) lastComponent, JackEditTree.this, false);
        }
    }

    // ========== ContentListener Implementation ==========
    private class ContentListenerImpl implements ContentListener {

        @Override
        public void onCommand(String commandId, Object trigger) {
            if (master != null && master.getActiveEditor() != JackEditTree.this) {
                return;
            }
            switch (commandId) {
                case EDIT_ADD_NODE ->
                    addNode();
                case EDIT_ADD_ANNOTATION ->
                    addAnnotation();
                case EDIT_ADD_PREPARED ->
                    addPreparedNode(trigger);
                case EDIT_DELETE_NODE ->
                    deleteNode();
                case EDIT_RENAME_NODE ->
                    renameNode();
                case EDIT_COPY ->
                    copySelection(false);
                case EDIT_CUT ->
                    copySelection(true);
                case EDIT_PASTE ->
                    pasteClipboard();
                case EDIT_PASTE_UNDERNEATH ->
                    pasteClipboardUnderneath();
                default -> {
                    if (commandId.startsWith(EDIT_SORT_PREFIX)) {
                        sortBy(commandId.substring(EDIT_SORT_PREFIX.length()));
                    }
                }
            }
        }
    }

    /**
     * Sorts the children of the selected array property by the named whitelisted comparator
     * ({@code @sortableList:<field>}, sstnode-konzept.md): the name resolves against the field's comparator
     * declarations, the spec is parsed on use ({@code DslComparatorDef.toComparator()}) and the sort runs as one
     * undoable {@link SortNodesCommand} via the undo manager.
     *
     * @param comparatorName the whitelist name, e.g. {@code "byAge"}
     */
    private void sortBy(String comparatorName) {
        if (readonly || master == null || comparatorName == null || comparatorName.isBlank()) {
            return;
        }
        final TreePath path = jtree.getSelectionPath();
        if (path == null) {
            return;
        }
        final Object uo = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        final EditTree editTree = getModel() != null ? getModel().getEditTree() : null;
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
                master.getUndoManager().executeCommand(mapCmd);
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
            master.getUndoManager().executeCommand(command);
        }
    }

    // ========== FocusListener Implementation ==========
    private class FocusListenerImpl implements FocusListener {

        @Override
        public void onFocusGained() {
            // report the currently selected node again
            if (master != null && master.getActiveEditor() == JackEditTree.this) {
                DefaultMutableTreeNode node
                        = (DefaultMutableTreeNode) jtree.getLastSelectedPathComponent();
                master.fireSelection(node, JackEditTree.this, false);
            }
        }

        @Override
        public void onFocusLost() {
            if (jtree.isEditing()) {
                jtree.cancelEditing();
            }
        }
    }

    // ========== UndoRedoListener Implementation ==========
    private class UndoRedoListenerImpl implements UndoRedoListener {

        @Override
        public void onUndo(Integer level, TreeModel model, CommandResult cmdResult) {

            doRefreshIfModel(model, cmdResult);
        }

        @Override
        public void onExecute(Integer level, TreeModel model, CommandResult cmdResult) {
            doRefreshIfModel(model, cmdResult);
        }

        @Override
        public void onSkipped(Integer level, TreeModel model, EditCommand command) {
            // NoOp here
        }

        private void doRefreshIfModel(TreeModel model, CommandResult cmdResult) {
            if (model != jtree.getModel()) {
                return;
            }
            Runnable uiTask = () -> applyUndoRedoResult(cmdResult);
            SwingUtilities.invokeLater(uiTask);
        }

        private void applyUndoRedoResult(CommandResult result) {
            boolean fallbackReload = false;

            for (JackUpdateAction update : result.getUpdateActions()) {
                switch (update) {
                    case REBUILD_AFFECTED -> {
                        fallbackReload = handleRebuildAffected(result);
                        break;
                    }
                    case SELECT_ADDED -> {
                        selectEditNodes(result.getAddedNodes());
                        break;
                    }
                    case SELECT_UPDATED -> {
                        selectEditNodes(result.getUpdatedNodes());
                        break;
                    }
                    default -> {
                        // Unknown update action, consider fallback reload to ensure consistency.
                        fallbackReload = true;
                    }
                }
                if (fallbackReload) {
                    break;
                }
            }

            if (fallbackReload) {
                getModel().rebuildFromDomain();
                revalidate();
                repaint();
                return;
            }

            // The label of an edited node feeds the labels of its ancestors (value summaries,
            // array contents): refresh the whole ancestor chain, so a changed parent re-renders
            // with the right width. JTree recomputes the row bounds only for nodes it hears about.
            for (EditNode editNode : result.getAffectedNodes()) {
                getModel().refreshAncestorRendering(editNode);
            }

            // The hard parse validated synchronously with the command: report the problems of
            // the affected nodes at once. The 200ms walk stays the safety net for the soft mode,
            // where the background parser finishes asynchronously.
            for (EditNode editNode : result.getAffectedNodes()) {
                if (editNode instanceof EditNodeAbstract absNode) {
                    logParseProblemIfChanged(absNode, absNode.getEditId());
                }
            }
        }

        private boolean handleRebuildAffected(CommandResult result) {
            boolean fallbackReload = false;
            for (EditNode editNode : result.getAffectedNodes()) {
                fallbackReload |= !handleRebuildNode(editNode);
            }
            return fallbackReload;
        }

        private boolean handleRebuildNode(EditNode editNode) {
            if (editNode == null) {
                return false;
            }
            JackTreeModel model = getModel();
            DefaultMutableTreeNode mutableTreeNode = model.findNodeByIdAndRange(
                    editNode.getEditId(), editNode.getLeftRange(), editNode.getTimesRange());
            if (mutableTreeNode == null) {
                return true;
            }
            TreePath rootPath = new TreePath(mutableTreeNode.getPath());
            Map<Long, LongPairLeftTimes> expandedEditIds = saveExpandedEditIds(rootPath);
            mutableTreeNode.removeAllChildren();
            model.buildSubtreeStructureChanged(mutableTreeNode, editNode);

            restoreExpandedPaths(expandedEditIds);
            return true;
        }

        private boolean handleUpdatedNode(EditNode editNode) {
            if (editNode == null) {
                return false;
            }

            JackTreeModel model = getModel();
            DefaultMutableTreeNode swingNode = model.findNodeByIdAndRange(
                    editNode.getEditId(), editNode.getLeftRange(), editNode.getTimesRange());
            if (swingNode == null) {
                return false;
            }

            swingNode.setUserObject(editNode);
            model.nodeChanged(swingNode);
            return true;
        }

        private boolean handleAddedNode(EditNode editNode) {
            if (editNode == null) {
                return false;
            }

            JackTreeModel model = getModel();
            DefaultMutableTreeNode swingNode = model.findNodeByIdAndRange(
                    editNode.getEditId(), editNode.getLeftRange(), editNode.getTimesRange());
            if (swingNode != null) {
                return true;
            }

            EditNode parentEditNode = editNode.getParent();
            if (parentEditNode == null) {
                return false;
            }

            DefaultMutableTreeNode parentSwingNode = model.findNodeById(parentEditNode.getEditId());
            if (parentSwingNode == null) {
                return false;
            }

            DefaultMutableTreeNode newSwingNode = JackTreeModel.buildSubtree(editNode);
            int index = model.resolveChildIndex(parentEditNode, editNode);
            if (index < 0 || index > parentSwingNode.getChildCount()) {
                index = parentSwingNode.getChildCount();
            }

            model.insertNodeInto(newSwingNode, parentSwingNode, index);
            return true;
        }

        private boolean handleRemovedNode(EditNode editNode) {
            if (editNode == null) {
                return false;
            }

            JackTreeModel model = getModel();
            DefaultMutableTreeNode swingNode = model.findNodeById(editNode.getEditId());
            if (swingNode == null) {
                return false;
            }

            if (swingNode.getParent() != null) {
                model.removeNodeFromParent(swingNode);
            } else {
                return false;
            }

            return true;
        }
    }

    // ========== JackEditTree itself ==========
    @Override
    public JackMasterControl getJackMaster() {
        return master;
    }

    protected JCheckBox getLinkCheckBox() {
        return linkCheckBox;
    }

    JCheckBox getDiffCheckBox() {
        return diffCheckBox;
    }

    /**
     * Sets the diff marks of this tree (concept docs/koncepts/CONCEPT_TreeDiffView.md section 4). The controller fills the map
     * when the diff view opens or re-diffs; null clears it. The renderer reads it at paint time - null renders
     * exactly as without the diff view.
     *
     * @param marks the marks keyed by node, or null for none.
     */
    public void setDiffMarks(Map<EditNodeAbstract, DiffMark> marks) {
        this.diffMarks = marks;
    }

    /**
     * Returns the diff marks of this tree.
     *
     * @return the map keyed by node, or null when this tree shows no marks.
     */
    public Map<EditNodeAbstract, DiffMark> getDiffMarks() {
        return diffMarks;
    }

    @Override
    public JTree getTree() {
        return jtree;
    }

    @Override
    public JackTreeModel getModel() {
        return (JackTreeModel) jtree.getModel();
    }

    /**
     * Stops the parse refresh timer. Should be called when the editor tab is closed or hidden.
     */
    public void stopParseRefreshTimer() {
        if (parseRefreshTimer != null) {
            parseRefreshTimer.stop();
        }
    }

    /**
     * Starts the parse refresh timer if it was stopped.
     */
    public void startParseRefreshTimer() {
        if (parseRefreshTimer != null && !parseRefreshTimer.isRunning()) {
            parseRefreshTimer.start();
        }
    }

    /**
     * Activates or deactivates the parse refresh timer based on whether this editor tab is currently visible.
     *
     * @param active true to start the timer, false to stop it
     */
    public void setParseTimerActive(boolean active) {
        if (active) {
            startParseRefreshTimer();
        } else {
            stopParseRefreshTimer();
        }
    }

    /**
     * Polls the EditTree for ParseState changes and triggers node repaints for nodes whose state has changed since the
     * last tick.
     */
    private void refreshParseStates() {
        JackTreeModel model = getModel();
        if (model == null) {
            return;
        }
        EditTree editTree = model.getEditTree();
        if (editTree == null) {
            return;
        }
        EditNodeAbstract root = editTree.getRoot();
        if (root == null) {
            return;
        }
        checkNodeChanged(root, model);
        reportDiffStaleness();
    }

    /**
     * Feeds the staleness of the diff marks into the container's header summary (concept docs/koncepts/CONCEPT_TreeDiffView.md
     * section 5): the marks self-validate per node at paint time; this walk only aggregates the count for the
     * "N of M marks outdated" line, riding the existing 200ms tick of the parse refresh.
     */
    private void reportDiffStaleness() {
        if (diffMarks == null || diffMarks.isEmpty()) {
            return;
        }
        int stale = 0;
        for (Map.Entry<EditNodeAbstract, DiffMark> entry : diffMarks.entrySet()) {
            if (entry.getKey().getMerkleHash() != entry.getValue().getMerkleHashAtDiff()) {
                stale++;
            }
        }
        if (javax.swing.SwingUtilities.getAncestorOfClass(JackEditTreeContainer.class, this)
                instanceof JackEditTreeContainer container) {
            container.updateDiffStaleness(stale, diffMarks.size());
        }
    }

    /**
     * Recursively checks a node and its children for ParseState changes. If a node's ParseState has changed, the
     * corresponding Swing node is repainted via model.nodeChanged().
     */
    private void checkNodeChanged(EditNodeAbstract node, JackTreeModel model) {
        if (node == null) {
            return;
        }
        Long id = node.getEditId();
        ParseState current = node.getParseState();
        ParseState last = lastParseStates.get(id);
        if (last != current) {
            lastParseStates.put(id, current);
            DefaultMutableTreeNode swingNode = model.findNodeByIdAndRange(
                    node.getEditId(), node.getLeftRange(), node.getTimesRange());
            if (swingNode != null) {
                model.nodeChanged(swingNode);
            }
        }
        logParseProblemIfChanged(node, id);
        for (EditNode child : node.getChildren()) {
            if (child instanceof EditNodeAbstract absChild) {
                checkNodeChanged(absChild, model);
            }
        }
    }

    /**
     * Writes a parse problem of a node into the Fast Log ("parser" type) whenever its problem
     * signature - the edit status plus the edit message - changes: the parse rejections would
     * otherwise stay silent, the node label shows only the status color, nothing tells the user
     * what went wrong (an invalid field name in the hard parse mode, for example). Two call
     * sites cover both parse modes: the command result (the hard parse validates synchronously,
     * the problem is known the moment the command finishes) and the 200ms refresh walk, the
     * safety net for the soft mode, where the background parser finishes asynchronously.
     * Unchanged problems are logged once - the signature memory deduplicates across both
     * sites - and solved problems reset the signature silently. The message names the parse
     * mode, the node and the edit message of the parser.
     *
     * @param node the node to check
     * @param id the edit id of the node, the key of the signature memory
     */
    private void logParseProblemIfChanged(EditNodeAbstract node, Long id) {
        final EditStatus status = node.getEditStatus();
        final boolean problem = status == EditStatus.ERROR || status == EditStatus.WARNING;
        final String message = node.getEditMessage() == null ? "" : node.getEditMessage();
        final String signature = problem ? status.getLiteral() + ": " + message : "";
        if (signature.equals(lastProblemSignatures.get(id))) {
            return;
        }
        lastProblemSignatures.put(id, signature);
        if (!problem) {
            return;
        }
        final EditTree editTree = getModel() != null ? getModel().getEditTree() : null;
        final String modePrefix = editTree != null
                ? "[" + editTree.getParseMode() + "] " : "";
        final String name = node.getName() == null ? "?" : node.getName();
        if (master != null) {
            master.getFastLog().tryWrite("parser",
                    modePrefix + "parse problem at '" + name + "': " + status.getLiteral() + " - " + message);
        }
    }

    JPanel getHeaderPanel() {
        return headerPanel;
    }

    JLabel getResourceLabel() {
        return resourceLabel;
    }

    /**
     * Updates the resource label and the parse mode combo from the current EditTree. The label shows "&lt;provider
     * synonym&gt;; no model" or "&lt;provider synonym&gt;; model = &lt;model name&gt;". Without a model the combo shows
     * "without semantics" and is disabled.
     */
    public void refreshResourceInfo() {
        final EditTree editTree = getModel().getEditTree();
        final String providerName = editTree != null && editTree.getProviderName() != null
                ? editTree.getProviderName()
                : THIS_SYNONYM;
        final JsonModelDescriptor descriptor = editTree != null
                ? editTree.getJsonModelDescriptor()
                : null;
        if (descriptor != null) {
            resourceLabel.setText(providerName + "; model = " + descriptor.getModelName());
            parseModeBox.setSelectedItem(editTree != null ? editTree.getParseMode() : ParseMode.SOFT_PARSE);
            parseModeBox.setEnabled(true);
        } else {
            resourceLabel.setText(providerName + "; no model");
            parseModeBox.setSelectedItem(ParseMode.WITHOUT_SEMANTICS);
            parseModeBox.setEnabled(false);
        }
    }

    /**
     * Handles parse mode selections. The selected mode is applied to the EditTree. "hard parse" is only accepted when
     * every node of the tree has the edit status OKAY; otherwise the offending nodes are published as "parse problems"
     * to the search results, an error message asks the user to fix the parse errors first, and the combo falls back to
     * the tree's current mode.
     */
    private void onParseModeSelected() {
        EditTree editTree = getModel().getEditTree();
        if (editTree == null) {
            return;
        }
        ParseMode selected = (ParseMode) parseModeBox.getSelectedItem();
        if (selected == editTree.getParseMode()) {
            return;
        }
        if (selected == ParseMode.HARD_PARSE) {
            List<DefaultMutableTreeNode> problems = collectParseProblems();
            if (!problems.isEmpty()) {
                if (master != null) {
                    master.fireParseProblems(this, problems);
                }
                JOptionPane.showMessageDialog(this,
                        "Hard parse requires the tree to be parsed completely without errors.\n"
                        + "The " + problems.size() + " parse problems are listed in the search results.\n"
                        + "Please fix the parse errors first.",
                        "Hard parse",
                        JOptionPane.WARNING_MESSAGE);
                parseModeBox.setSelectedItem(editTree.getParseMode());
                return;
            }
        }
        if (!editTree.setParseMode(selected)) {
            parseModeBox.setSelectedItem(editTree.getParseMode());
            return;
        }
        if (master != null) {
            master.fireParseModeChanged(this, selected);
        }
    }

    /**
     * Collects the swing nodes of all tree nodes whose edit status is not OKAY.
     *
     * @return the offending nodes, empty when the tree is parsed completely
     */
    private List<DefaultMutableTreeNode> collectParseProblems() {
        List<DefaultMutableTreeNode> problems = new ArrayList<>();
        EditTree editTree = getModel().getEditTree();
        if (editTree != null) {
            collectNodesNotOkay(editTree.getRoot(), problems);
        }
        return problems;
    }

    /**
     * Recursively collects the swing nodes of all nodes with an edit status other than OKAY.
     *
     * @param node the node to check together with its children
     * @param problems the list the offending swing nodes are added to
     */
    private void collectNodesNotOkay(EditNodeAbstract node, List<DefaultMutableTreeNode> problems) {
        if (node == null) {
            return;
        }
        if (node.getEditStatus() != EditStatus.OKAY) {
            DefaultMutableTreeNode swingNode = getModel().findNodeByIdAndRange(
                    node.getEditId(), node.getLeftRange(), node.getTimesRange());
            if (swingNode != null) {
                problems.add(swingNode);
            }
        }
        for (EditNode child : node.getChildren()) {
            if (child instanceof EditNodeAbstract absChild) {
                collectNodesNotOkay(absChild, problems);
            }
        }
    }

    public boolean isReadonly() {
        return readonly;
    }

    @Override
    public String getDisplayName() {
        return resourceLabel.getText();
    }

    public void setReadonly(boolean readonly) {
        this.readonly = readonly;
        if (transferHandler != null) {
            transferHandler.setReadonly(readonly);
        }
        if (jtree.getCellEditor() instanceof JsonJackTreeCellEditor cellEditor) {
            cellEditor.setReadonly(readonly);
        }
    }

    private TreePath findPath(DefaultMutableTreeNode root, DefaultMutableTreeNode target) {
        if (root == target) {
            return new TreePath(root.getPath());
        }
        for (int i = 0; i < root.getChildCount(); i++) {
            DefaultMutableTreeNode child = (DefaultMutableTreeNode) root.getChildAt(i);
            TreePath path = findPath(child, target);
            if (path != null) {
                return path;
            }
        }
        return null;
    }

    /**
     * Selects the given EditNodeAbstract nodes in the tree.Finds the corresponding tree nodes and sets the selection
     * paths.
     *
     * @param nodes
     */
    public void selectEditNodes(EditNodeAbstract[] nodes) {
        if (nodes == null || nodes.length == 0) {
            return;
        }

        TreePath[] paths = new TreePath[nodes.length];
        int pathCount = 0;

        for (EditNodeAbstract node : nodes) {
            DefaultMutableTreeNode treeNode = getModel().findNodeByIdAndRange(
                    node.getEditId(), node.getLeftRange(), node.getTimesRange());
            if (treeNode != null) {
                paths[pathCount++] = new TreePath(treeNode.getPath());
            }
        }

        if (pathCount > 0) {
            TreePath[] selectedPaths = new TreePath[pathCount];
            System.arraycopy(paths, 0, selectedPaths, 0, pathCount);
            jtree.setSelectionPaths(selectedPaths);
            if (selectedPaths.length > 0) {
                jtree.scrollPathToVisible(selectedPaths[0]);
            }
        }
    }

    public record LongPairLeftTimes(long left, long times) {

    }

    private Map<Long, LongPairLeftTimes> saveExpandedEditIds(TreePath rootPath) {
        Map<Long, LongPairLeftTimes> editIds = new HashMap<>();
        Enumeration<TreePath> e = jtree.getExpandedDescendants(rootPath);
        if (e != null) {
            while (e.hasMoreElements()) {
                TreePath path = e.nextElement();
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
                Object userObject = node.getUserObject();
                if (userObject instanceof EditNodeAbstract editNode) {
                    editIds.put(editNode.getEditId(), new LongPairLeftTimes(editNode.getLeftRange(), editNode.getTimesRange()));
                }
            }
        }
        return editIds;
    }

    private void restoreExpandedPaths(Map<Long, LongPairLeftTimes> editIds) {
        if (editIds == null || editIds.isEmpty()) {
            return;
        }
        JackTreeModel model = getModel();
        for (Long editId : editIds.keySet()) {
            LongPairLeftTimes pair = editIds.get(editId);
            DefaultMutableTreeNode node = model.findNodeByIdAndRange(editId, pair.left(), pair.times());
            if (node != null) {
                TreePath path = new TreePath(node.getPath());
                jtree.expandPath(path);
            }
        }
    }

    private void addNode() {
        if (readonly) {
            return;
        }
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

        if (master != null) {
            master.getUndoManager().executeCommand(command);
        }
    }

    /**
     * Adds a new annotation to the selected node. The default name is doc: the basic model declares doc:* on every
     * type, so the fresh annotation binds OKAY immediately instead of arriving as a tolerated free annotation. Under a
     * field property the annotation anchors at the field (composite), under an object at the object level.
     */
    private void addAnnotation() {
        if (readonly) {
            return;
        }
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

        if (master != null) {
            master.getUndoManager().executeCommand(command);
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
        if (readonly) {
            return;
        }
        if (!(trigger instanceof EditNodeAbstract prepared)) {
            return; // Secure
        }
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

        if (master != null) {
            master.getUndoManager().executeCommand(command);
        }
    }

    private void deleteNode() {
        if (readonly) {
            return;
        }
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
        if (master != null) {
            master.getUndoManager().executeCommand(command);
        }
    }

    private void renameNode() {
        if (readonly) {
            return;
        }
        TreePath path = jtree.getSelectionPath();
        if (path != null) {
            jtree.startEditingAtPath(path);
        }
    }

    private void copySelection(boolean cut) {
        if (readonly && cut) {
            return;
        }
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
        java.util.Set<Long> expandedNodeIds = saveExpandedNodeIdsForPaths(paths);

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

        master.getUndoManager().executeCommand(command);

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
     * @param paths the TreePath array
     * @return set of the expanded node ids
     */
    private java.util.Set<Long> saveExpandedNodeIdsForPaths(TreePath[] paths) {
        java.util.Set<Long> expandedIds = new java.util.HashSet<>();
        for (TreePath path : paths) {
            collectExpandedNodeIds(path, expandedIds);
        }
        return expandedIds;
    }

    /**
     * Recursively collects all expanded nodes below a path. Only nodes whose path is expanded are added to the
     * list.
     */
    private void collectExpandedNodeIds(TreePath path, java.util.Set<Long> expandedIds) {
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
                collectExpandedNodeIds(childPath, expandedIds);
            }
        }
    }

    private void pasteClipboard() {
        if (readonly) {
            return;
        }
        if (master == null) {
            return;
        }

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

        master.getUndoManager().executeCommand(command);

        // Select the pasted nodes - fire selection to update properties
        if (master != null && master.getActiveEditor() == this) {
            DefaultMutableTreeNode sel = (DefaultMutableTreeNode) jtree.getLastSelectedPathComponent();
            master.fireSelection(sel, this, false);
        }
    }

    private void pasteClipboardUnderneath() {
        if (readonly) {
            return;
        }
        if (master == null) {
            return;
        }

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

        master.getUndoManager().executeCommand(command);

        // Select the pasted nodes - fire selection to update properties
        if (master != null && master.getActiveEditor() == this) {
            DefaultMutableTreeNode sel = (DefaultMutableTreeNode) jtree.getLastSelectedPathComponent();
            master.fireSelection(sel, this, false);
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
        final EditTree tree = getModel().getEditTree();
        if (tree == null || tree.getParseMode() != ParseMode.HARD_PARSE
                || tree.getJsonModelDescriptor() == null) {
            return true;
        }
        final EditNodeAbstract[] candidates = clipboardManager.getStash(stashName).getNodes();
        final HardPasteProbe.Result probe = HardPasteProbe.probe(tree, targetData, candidates);
        if (probe.fits()) {
            return true;
        }
        final int answer = JOptionPane.showOptionDialog(this,
                "<html>The clipboard content does not fit here: " + probe.getProblem()
                + "<br>Switch to soft parse?</html>",
                "Hard parse state",
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null,
                new Object[]{"Switch to soft parse", "Cancel"}, "Cancel");
        if (answer != 0) {
            return false;
        }
        tree.setParseMode(ParseMode.SOFT_PARSE);
        parseModeBox.setSelectedItem(ParseMode.SOFT_PARSE);
        if (master != null) {
            master.fireParseModeChanged(this, ParseMode.SOFT_PARSE);
        }
        return true;
    }
}
