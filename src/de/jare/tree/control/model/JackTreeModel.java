/*
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.control.model;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditNodePropertyArr;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.lang.JsonTerms;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;

/**
 *
 * @author Jansuch Rentenatus
 */
public class JackTreeModel extends DefaultTreeModel {

    private final EditTree editTree;

    public JackTreeModel(String rootName) {
        this(new EditTree("{" + rootName + "}"));
    }

    public JackTreeModel(EditTree editTree) {
        super(buildRoot(editTree));
        this.editTree = editTree;
    }

    public EditTree getEditTree() {
        return editTree;
    }

    /**
     * Returns the JsonModelDescriptor from the underlying EditTree.
     *
     * @return the model descriptor, or {@code null} if not set
     */
    public de.jare.jsoncasted.model.descriptor.JsonModelDescriptor getJsonModelDescriptor() {
        if (editTree == null) {
            return null;
        }
        return editTree.getJsonModelDescriptor();
    }

    public DefaultMutableTreeNode findNodeByIdAndRange(long id, long left, long times) {
        return findNodeByIdAndRange(id, left, times, (DefaultMutableTreeNode) getRoot(), true);
    }

    /**
     * The tree cell editor returns the typed text; the rename itself ran as a command
     * through the editor (see JsonJackTreeCellEditor). The default implementation of
     * DefaultTreeModel would plant that String as the user object of the swing node -
     * the node keeps rendering, but every id-based walk skips or crashes on it until
     * the next full rebuild (ClassCastException in the fallback of findNodeById). The
     * swing node keeps its EditNode payload instead; the repaint fires as usual.
     *
     * @param path the path of the edited node
     * @param newValue the editor value, ignored here
     */
    @Override
    public void valueForPathChanged(TreePath path, Object newValue) {
        if (path != null && path.getLastPathComponent() instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof EditNode) {
            nodeChanged(dmtn);
        }
    }

    public DefaultMutableTreeNode findNodeByIdAndRange(long id, long left, long times, boolean fallback) {
        return findNodeByIdAndRange(id, left, times, (DefaultMutableTreeNode) getRoot(), fallback);
    }

    public DefaultMutableTreeNode findNodeByIdAndRange(long id, long left, long times, DefaultMutableTreeNode DMStart, boolean fallback) {
        DefaultMutableTreeNode ret = findNodeByIdAndRange(id, left, times, DMStart);
        if (ret == null && fallback) {
            return findNodeById(id, DMStart);
        }
        return ret;
    }

    private DefaultMutableTreeNode findNodeByIdAndRange(long id, long left, long times, DefaultMutableTreeNode DMStart) {
        if (DMStart == null) {
            return null;
        }
        if (!(DMStart.getUserObject() instanceof EditNodeAbstract startNode)) {
            return null;
        }
        // Check if current node matches the id
        if (startNode.getEditId() == id) {
            return DMStart;
        }

        // Iterate through all children
        for (int i = 0; i < DMStart.getChildCount(); i++) {
            DefaultMutableTreeNode DMChild = (DefaultMutableTreeNode) DMStart.getChildAt(i);
            if (!(DMChild.getUserObject() instanceof EditNodeAbstract child)) {
                continue;
            }
            if (child == null) {
                continue;
            }

            // If child matches the id, return it
            if (child.getEditId() == id) {
                return DMChild;
            }

            // Check if timesRange is greater than times - use old method
            if (child.getTimesRange() > times) {
                DefaultMutableTreeNode DMResult = findNodeById(id, DMChild);
                if (DMResult != null) {
                    return DMResult;
                }
                continue;
            }

            // Check if left is within the child's range (inclusive)
            if (left >= child.getLeftRange() && left <= child.getRightRange()) {
                DefaultMutableTreeNode DMResult = findNodeByIdAndRange(id, left, times, DMChild);
                if (DMResult != null) {
                    return DMResult;
                }
            }

        }
        return null;
    }

    public DefaultMutableTreeNode findNodeById(long id) {
        return findNodeById(id, (DefaultMutableTreeNode) getRoot());
    }

    public DefaultMutableTreeNode findNodeById(long id, DefaultMutableTreeNode DMStart) {
        if (DMStart == null) {
            return null;
        }

        java.util.ArrayDeque<DefaultMutableTreeNode> stack = new java.util.ArrayDeque<>();
        stack.push(DMStart);

        while (!stack.isEmpty()) {
            DefaultMutableTreeNode node = stack.pop();

            // foreign payloads (a planted String, for example) are no edit nodes: skip
            // them instead of crashing the walk - they carry no id to match anyway
            if (!(node.getUserObject() instanceof EditNode edNode)) {
                continue;
            }

            if (edNode.getEditId() == id) {
                return node;
            }

            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                TreeNode child = node.getChildAt(i);
                if (child != null) {
                    stack.push((DefaultMutableTreeNode) child);
                }
            }
        }

        return null;
    }

    public void buildSubtreeStructureChanged(DefaultMutableTreeNode mutableTreeNode, EditNode editNode) {
        buildSubtree(mutableTreeNode, editNode);
        nodeStructureChanged(mutableTreeNode);
    }

    /**
     * Refreshes the rendering of every ancestor of the given node, up to the root: the label of
     * an edited node feeds the labels of its ancestors (an array property, for example, shows
     * the live summary of its children), and JTree recomputes the row bounds only for nodes it
     * hears about - a repainted ancestor follows the new content with the right width. The node
     * itself and its subtree are not touched. The root carries no parent, so DefaultTreeModel
     * fires no change event for it; no object label aggregates children, there is nothing to
     * refresh.
     *
     * @param editNode the node whose ancestors are refreshed, may be {@code null}
     */
    public void refreshAncestorRendering(EditNode editNode) {
        EditNode parent = editNode == null ? null : editNode.getParent();
        while (parent != null) {
            DefaultMutableTreeNode swingNode = findNodeByIdAndRange(
                    parent.getEditId(), parent.getLeftRange(), parent.getTimesRange());
            if (swingNode != null) {
                nodeChanged(swingNode);
            }
            parent = parent.getParent();
        }
    }

    /**
     * A link reference stub that sits directly under a plain property node (Object → Property → link Object)
     * is NOT shown as its own swing row: the property row renders the link inline (label → syn::id on the
     * right side). The EditTree keeps the stub - only the swing presentation compacts it. A WHOLE-ARRAY
     * diamond link ({@code "field": <"syn::id">}) needs no special case: its JSON value node is the stub
     * object, so the property type is OBJECT (JsonTreeConverter sets the type from the JSON value, the
     * model never re-types properties) and the stub compacts by this plain rule. Link items INSIDE an
     * array (children of an ARRAY property) are never hidden - even a single linked element keeps its
     * row, because an array value stays type ARRAY.
     *
     * @param parent the edit parent node
     * @param child the edit child node
     * @return true when the child is a link leaf that the swing tree must not show as its own row
     */
    public static boolean isHiddenLinkLeaf(EditNode parent, EditNode child) {
        // @woodHidden field (annotations concept): the field descriptor declares the annotation - the
        // property gets no swing row, but the EditTree (and with it parse/save) keeps the field untouched.
        if (child instanceof EditNodeProperty prop && prop.getJsonField() != null
                && prop.getJsonField().getAnnotation(JsonTerms.TERM_ANNOTATION_WOOD_HIDDEN) != null) {
            return true;
        }
        // arr nodes only occur nested (array inside array); their elements are always shown.
        // array properties (type ARRAY) keep all item rows - the whole-array diamond link has
        // type OBJECT (stub object as the JSON value) and is covered by the plain rule above
        return parent instanceof EditNodeProperty prop && !(parent instanceof EditNodePropertyArr)
                && prop.getType() != de.jare.jsoncasted.lang.JsonNodeType.ARRAY
                && child instanceof EditNodeObject obj && obj.isLinkReference();
    }

    /**
     * The swing anchor of an edit node: the node's own swing node, or - for a hidden link leaf - the swing
     * node of its parent property row (which renders the link inline).
     *
     * @param model the tree model
     * @param node the edit node
     * @return the swing node to anchor rows/lines/selection on, or null when not present
     */
    public static DefaultMutableTreeNode swingAnchorOf(JackTreeModel model, EditNodeAbstract node) {
        if (model == null || node == null) {
            return null;
        }
        DefaultMutableTreeNode swing = model.findNodeByIdAndRange(
                node.getEditId(), node.getLeftRange(), node.getTimesRange());
        if (swing != null) {
            return swing;
        }
        final EditNode parent = node.getParent();
        if (parent != null && isHiddenLinkLeaf(parent, node)) {
            return model.findNodeByIdAndRange(parent.getEditId(), parent.getLeftRange(), parent.getTimesRange());
        }
        return null;
    }

    private DefaultMutableTreeNode buildSubtree(DefaultMutableTreeNode rootNode, EditNode editNode) {
        rootNode.setUserObject(editNode);

        int childCount = getChildCountSafe(editNode);
        for (int i = 0; i < childCount; i++) {
            EditNode childEditNode = getChildSafe(editNode, i);
            if (childEditNode != null && !isHiddenLinkLeaf(editNode, childEditNode)) {
                DefaultMutableTreeNode newChildSwingNode = buildSubtree(childEditNode);
                rootNode.add(newChildSwingNode);
            }
        }
        return rootNode;
    }

    private static DefaultMutableTreeNode buildRoot(EditTree editTree) {
        return buildSubtree(editTree.getRoot());
    }

    public static DefaultMutableTreeNode buildSubtree(EditNode editNode) {
        DefaultMutableTreeNode swingNode = new DefaultMutableTreeNode(editNode);

        int childCount = getChildCountSafe(editNode);
        for (int i = 0; i < childCount; i++) {
            EditNode child = getChildSafe(editNode, i);
            if (child != null && !isHiddenLinkLeaf(editNode, child)) {
                swingNode.add(buildSubtree(child));
            }
        }
        return swingNode;
    }

    public void rebuildFromDomain() {
        DefaultMutableTreeNode newRoot = buildSubtree(editTree.getRoot());
        setRoot(newRoot);
        reload();
    }

    /**
     * Resolves the index of the child in the SWING row order of the parent - hidden link leaves
     * ({@link #isHiddenLinkLeaf}) are not swing rows, so they are skipped here.
     *
     * @param parent the edit parent node
     * @param child the edit child node
     * @return the swing child index of the child, or -1 when the child is not present (or hidden)
     */
    public int resolveChildIndex(EditNode parent, EditNode child) {
        int count = getChildCountSafe(parent);
        int visible = 0;
        for (int i = 0; i < count; i++) {
            EditNode current = getChildSafe(parent, i);
            if (current == null || isHiddenLinkLeaf(parent, current)) {
                continue;
            }
            if (current == child) {
                return visible;
            }
            visible++;
        }
        return -1;
    }

    private static int getChildCountSafe(EditNode node) {
        try {
            return node.getChildCount();
        } catch (Exception ex) {
            return 0;
        }
    }

    private static EditNode getChildSafe(EditNode node, int index) {
        try {
            return node.getChildAt(index);
        } catch (Exception ex) {
            return null;
        }
    }

}
