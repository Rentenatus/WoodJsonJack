/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.lang.JsonTerms;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.JsonObjectWriter;
import de.jare.jsoncasted.io.convertservice.WoodElementResolver;
import de.jare.jsoncasted.project.ProjectFileService;
import de.jare.jsoncasted.project.WoodProjectDefinition;
import de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor;
import de.jare.jsoncasted.model.descriptor.JsonModelDescriptor;
import de.jare.jsoncasted.model.descriptor.JsonTypeDescriptor;
import de.jare.jsoncasted.model.descriptor.def.JsonModelDescriptorDefinition;
import de.jare.tree.control.model.JackTreeModel;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.swing.JTree;
import javax.swing.Timer;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * Controller of the Model pane mode (concept docs/concepts/model-view.md): the right pane shows
 * the model description file as its own read-only {@link EditTree}. {@link #activate()} loads (or reuses
 * from the cache) the description of the left tree and swaps it into the right tree; the model banner
 * names the file. Selection sync (left click &rarr; declaration right) is the next step.
 *
 * @author Janusch Rentenatus
 */
public class ModelViewController {

    /**
     * Cache entry: the loaded model tree plus the file stamp it was loaded from. A cache hit requires
     * an unchanged mtime AND size, so an edited description reloads on the next open.
     */
    public record CachedEntry(long lastModified, long size, EditTree tree) {
    }

    /** Default debounce before the right pane selection syncs after a selection change. */
    public static final int DEFAULT_SYNC_DELAY_MS = 400;

    private final JackEditTreeContainer container;

    private final javax.swing.event.TreeSelectionListener selectionListener = this::onSelection;
    private final javax.swing.event.TreeSelectionListener rightSelectionListener = this::onRightSelection;
    private Map<String, CachedEntry> cache = new HashMap<>();
    private EditBundle bundle;
    private boolean active;
    private EditTree modelTree;
    private String modelFileName = "";
    private int syncDelayMs = DEFAULT_SYNC_DELAY_MS;
    private Timer debounceTimer;
    private Timer rightDebounceTimer;
    private EditNodeAbstract pendingNode;
    /** typeName -> type declaration node of the model tree, indexed from the nodes' JsonTypeDescriptor. */
    private java.util.Map<String, EditNodeAbstract> typeIndex;
    /** "typeName#fieldName" -> field declaration node of the model tree (descriptor-level key). */
    private java.util.Map<String, EditNodeAbstract> fieldIndex;
    /** fieldName -> field declaration node, fallback when the owning type is unknown. */
    private java.util.Map<String, EditNodeAbstract> fieldOnlyIndex;
    /** reverse: right-side type declaration node -> its descriptor typeName. */
    private java.util.IdentityHashMap<EditNodeAbstract, String> typeNodeIndex;
    /** reverse: right-side field declaration node -> "typeName#fieldName". */
    private java.util.IdentityHashMap<EditNodeAbstract, String> fieldNodeIndex;
    private EditNodeAbstract pendingRightNode;
    private boolean syncingSelection;
    // current soft connection line (glass pane overlay): left instance node -> right declaration
    private EditNodeAbstract currentLeft;
    private EditNodeAbstract currentDecl;
    // all left nodes of the current overlay line bundle (right selection: every instance)
    private java.util.List<EditNodeAbstract> currentLefts = java.util.List.of();

    /**
     * Creates the controller for the given container. Not active until {@link #activate()}.
     *
     * @param container the editor container whose left/right trees this controller drives
     */
    public ModelViewController(JackEditTreeContainer container) {
        this.container = container;
    }

    /**
     * Sets the shared model cache (keyed by canonical path). When unset, a private cache is used.
     *
     * @param cache the shared cache, or null to reset to a private one
     */
    public void setModelCache(Map<String, CachedEntry> cache) {
        this.cache = cache != null ? cache : new HashMap<>();
    }

    /**
     * Sets the open bundle session (null for single-file tabs). A tab without its own
     * {@code _woodModel} file falls back to the bundle main tree's description.
     *
     * @param bundle the session bundle, or null
     */
    public void setBundle(EditBundle bundle) {
        this.bundle = bundle;
    }

    /**
     * @return true while the model mode is active.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Activates the mode: loads the description of the left tree into the right pane and starts the
     * selection sync (left click selects the declaration in the right pane).
     */
    public void activate() {
        if (active) {
            return;
        }
        active = true;
        openModelForLeftTree();
        container.getLeftTree().getTree().addTreeSelectionListener(selectionListener);
        container.getRightTree().getTree().addTreeSelectionListener(rightSelectionListener);
        // the selection may already hold a node (the mode was switched on with it selected) - an
        // unchanged selection fires no event, so schedule the current node explicitly. invokeLater:
        // openModelForLeftTree may still be settling the right pane on this EDT event, the sync must
        // run after it (modelTree loaded), not inside activate()
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (active) {
                final EditNodeAbstract current = selectedNode();
                if (current != null) {
                    schedule(current);
                }
            }
        });
    }

    /**
     * Deactivates the mode and cancels a pending sync. The right pane keeps the model tree until
     * another mode swaps it.
     */
    public void deactivate() {
        active = false;
        stopTimer();
        stopRightTimer();
        pendingNode = null;
        pendingRightNode = null;
        currentLeft = null;
        currentDecl = null;
        currentLefts = java.util.List.of();
        container.getLeftTree().getTree().removeTreeSelectionListener(selectionListener);
        container.getRightTree().getTree().removeTreeSelectionListener(rightSelectionListener);
        container.repaintOverlay();
    }

    /**
     * Sets the debounce delay before the right pane selection syncs.
     *
     * @param syncDelayMs delay in ms (0 = immediate on flush)
     */
    public void setSyncDelayMs(int syncDelayMs) {
        this.syncDelayMs = Math.max(0, syncDelayMs);
    }

    /**
     * Forces pending selection syncs (both directions) immediately (tests).
     */
    public void flush() {
        stopTimer();
        stopRightTimer();
        syncNow();
        syncRightNow();
    }

    private void onSelection(javax.swing.event.TreeSelectionEvent e) {
        if (!active || syncingSelection) {
            return;
        }
        final EditNodeAbstract node = selectedNode();
        if (node != null) {
            schedule(node);
        } else {
            stopTimer();
            pendingNode = null;
        }
    }

    private EditNodeAbstract selectedNode() {
        final TreePath[] paths = container.getLeftTree().getTree().getSelectionPaths();
        if (paths == null || paths.length == 0) {
            return null;
        }
        if (paths[0].getLastPathComponent() instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof EditNodeAbstract node) {
            return node;
        }
        return null;
    }

    private void schedule(EditNodeAbstract node) {
        pendingNode = node;
        if (debounceTimer == null) {
            debounceTimer = new Timer(syncDelayMs, ev -> syncNow());
        }
        debounceTimer.setDelay(syncDelayMs);
        debounceTimer.setRepeats(false);
        debounceTimer.restart();
    }

    /**
     * Object pane hook (concept docs/concepts/model-view.md section 5): a row selection in the
     * bottom Object pane carries the field property of the clicked row - it is scheduled through
     * the same debounced sync as a left-tree click, so the declaration of the field is selected
     * in the right model pane. Ignored while the mode is inactive; header/synthetic rows pass
     * null and are ignored as well.
     *
     * @param property the field property of the selected Object pane row, or null
     */
    public void syncFromObjectPane(EditNodeProperty property) {
        if (!active || property == null) {
            return;
        }
        schedule(property);
    }

    private void stopTimer() {
        if (debounceTimer != null) {
            debounceTimer.stop();
        }
    }

    void syncNow() {  // package-private: tests drive the sync deterministically
        final EditNodeAbstract node = pendingNode;
        if (node == null || modelTree == null) {
            return;
        }
        final EditNodeAbstract declaration = declarationOf(node);
        currentLeft = node;
        currentLefts = java.util.List.of(node);
        currentDecl = declaration;
        if (declaration != null) {
            selectInRight(declaration);
        }
        container.repaintOverlay();
    }

    /**
     * Sets the model tree of the right pane and builds the declaration indexes from the model
     * tree's own descriptor CONTENT (NOT from display node names): type entry objects register
     * under their child property {@code typeName}, field entry objects under {@code fieldName}
     * plus the owning type. declarationOf/syncRightNow resolve through these maps - the same
     * descriptor level the parser used on the left side.
     */
    private void setModelTree(EditTree tree) {
        modelTree = tree;
        typeIndex = new java.util.HashMap<>();
        fieldIndex = new java.util.HashMap<>();
        fieldOnlyIndex = new java.util.HashMap<>();
        typeNodeIndex = new java.util.IdentityHashMap<>();
        fieldNodeIndex = new java.util.IdentityHashMap<>();
        if (tree != null) {
            indexModelNode(tree.getRoot(), null);
        }
    }


    private void indexModelNode(EditNodeAbstract node, String currentType) {
        if (node == null) {
            return;
        }
        String typeHere = currentType;
        if (node instanceof EditNodeProperty p && p.getChildCount() == 1
                && p.getChildAt(0) instanceof EditNodeObject val) {
            // a MAP ENTRY: the key property NAME is the fachliche key. A value object with
            // fields/constructorParams is a type descriptor (describedTypes); any other map entry
            // below a known type is a field descriptor (map-style fields/constructorParams)
            if (childExists(val, JsonTerms.TERM_FIELDS) || childExists(val, JsonTerms.TERM_CONSTRUCTOR_PARAMS)) {
                typeIndex.putIfAbsent(p.getName(), p);
                typeNodeIndex.put(val, p.getName());
                typeNodeIndex.put(p, p.getName());
                typeHere = p.getName();
            } else if (currentType != null) {
                fieldIndex.putIfAbsent(currentType + "#" + p.getName(), p);
                fieldOnlyIndex.putIfAbsent(p.getName(), p);
                fieldNodeIndex.put(val, currentType + "#" + p.getName());
                fieldNodeIndex.put(p, currentType + "#" + p.getName());
            }
        }
        if (node instanceof EditNodeObject o) {
            // array-style entries: the described type/field names live in the descriptor CONTENT
            // (child properties "typeName" / "fieldName") - the model tree is parsed with the META
            // model, so getJsonType() would only carry meta types
            final String fieldName = childValue(o, JsonTerms.TERM_FIELD_NAME);
            if (fieldName != null && currentType != null) {
                fieldIndex.putIfAbsent(currentType + "#" + fieldName, o);
                fieldOnlyIndex.putIfAbsent(fieldName, o);
                fieldNodeIndex.put(o, currentType + "#" + fieldName);
            }
            final String typeName = childValue(o, JsonTerms.TERM_TYPE_NAME);
            if (typeName != null && fieldName == null) {
                // type declaration leaf — map entry (key branch above) or repo-tree contents list
                // (C5: classesRepo/interfacesRepo/enumsRepo/strategiesRepo); putIfAbsent dedups the
                // map-entry case where the key already indexed the same declaration
                typeHere = typeName;
                typeIndex.putIfAbsent(typeName, o);
                typeNodeIndex.put(o, typeName);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            indexModelNode(node.getChildAt(i), typeHere);
        }
    }

    /**
     * Maps a left-tree node to its declaration in the model tree (concept section 5): an
     * {@link EditNodeObject} with a resolved type maps to the type declaration node, an
     * {@link EditNodeProperty} with a resolved field maps to the field declaration - preferably under
     * the parent type's node. Name match on the node names (v1).
     *
     * @param node the selected left-tree node, not null.
     * @return the declaration node in the model tree, or null when the node carries no type/field.
     */
    public EditNodeAbstract declarationOf(EditNodeAbstract node) {
        if (modelTree == null) {
            return null;
        }
        if (node instanceof EditNodeObject obj && obj.getJsonType() != null) {
            final String typeName = obj.getJsonType().getTypeName();
            final EditNodeAbstract hit = typeIndex != null ? typeIndex.get(typeName) : null;
            return hit != null ? hit : findTypeEntry(modelTree.getRoot(), typeName);
        }
        if (node instanceof EditNodeProperty prop && prop.getJsonField() != null) {
            final JsonFieldDescriptor field = prop.getJsonField();
            if (prop.getParent() instanceof EditNodeObject owner && owner.getJsonType() != null) {
                final String key = owner.getJsonType().getTypeName() + "#" + field.getFieldName();
                EditNodeAbstract hit = fieldIndex != null ? fieldIndex.get(key) : null;
                if (hit == null && fieldOnlyIndex != null) {
                    hit = fieldOnlyIndex.get(field.getFieldName());
                }
                if (hit != null) {
                    return hit;
                }
            }
            final EditNodeAbstract fb = fieldOnlyIndex != null ? fieldOnlyIndex.get(field.getFieldName()) : null;
            return fb != null ? fb : findFieldEntry(modelTree.getRoot(), field.getFieldName());
        }
        return null;
    }

    /**
     * Finds a type declaration in the model tree: {@code describedTypes} is a map, so the type
     * entry is a property NODE named by the (qualified) type name - plain name match. Array-style
     * entries (child property {@code typeName} carrying the value) are matched as fallback.
     */
    private static EditNodeAbstract findTypeEntry(EditNodeAbstract scope, String typeName) {
        final EditNodeAbstract byName = findByName(scope, typeName);
        return byName != null ? byName : findEntryByChildValue(scope, JsonTerms.TERM_TYPE_NAME, typeName);
    }

    /**
     * Finds a field declaration in the model tree: {@code fields} is an ARRAY of descriptor
     * objects, so no node is named after the field - the entry object is the one whose child
     * property {@code fieldName} carries the field name as its value. Plain name match first
     * (map-style descriptions).
     */
    private static EditNodeAbstract findFieldEntry(EditNodeAbstract scope, String fieldName) {
        final EditNodeAbstract byName = findByName(scope, fieldName);
        return byName != null ? byName : findEntryByChildValue(scope, JsonTerms.TERM_FIELD_NAME, fieldName);
    }

    /**
     * Matches a map/array entry OBJECT: the node whose direct child property {@code keyName}
     * has {@code value} as its value.
     */
    private static EditNodeAbstract findEntryByChildValue(EditNodeAbstract node, String keyName, String value) {
        if (node == null || value == null) {
            return null;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            final EditNodeAbstract child = node.getChildAt(i);
            if (child instanceof EditNodeProperty prop && keyName.equals(prop.getName())
                    && value.equals(prop.getValue())) {
                return node;
            }
            final EditNodeAbstract hit = findEntryByChildValue(child, keyName, value);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static EditNodeAbstract findByName(EditNodeAbstract node, String name) {
        if (node == null || name == null) {
            return null;
        }
        if (name.equals(node.getName())) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            final EditNodeAbstract hit = findByName(node.getChildAt(i), name);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    // ---------- Phase 2: right click -> highlight all instances left (concept section 7) ----------

    private void onRightSelection(javax.swing.event.TreeSelectionEvent e) {
        if (!active || syncingSelection) {
            return;
        }
        final TreePath[] paths = container.getRightTree().getTree().getSelectionPaths();
        if (paths == null || paths.length == 0) {
            return;
        }
        if (paths[0].getLastPathComponent() instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof EditNodeAbstract node) {
            pendingRightNode = node;
            if (rightDebounceTimer == null) {
                rightDebounceTimer = new Timer(syncDelayMs, ev -> syncRightNow());
            }
            rightDebounceTimer.setDelay(syncDelayMs);
            rightDebounceTimer.setRepeats(false);
            rightDebounceTimer.restart();
        }
    }

    private void stopRightTimer() {
        if (rightDebounceTimer != null) {
            rightDebounceTimer.stop();
        }
    }

    void syncRightNow() {  // package-private: tests drive the sync deterministically
        EditNodeAbstract decl = pendingRightNode;
        if (decl == null || modelTree == null) {
            return;
        }
        // a clicked MAP KEY (property whose value is an object) syncs its VALUE, not the key
        if (decl instanceof EditNodeProperty key && key.getChildCount() > 0
                && key.getChildAt(0) instanceof EditNodeObject value) {
            decl = value;
        }
        // only type declarations and field declarations (cParam/normal fields) map - resolved
        // through the descriptor-level reverse index, NEVER by node-name string compare
        final String typeKey = typeNodeIndex != null ? typeNodeIndex.get(decl) : null;
        final String fieldKey = fieldNodeIndex != null ? fieldNodeIndex.get(decl) : null;
        final java.util.List<EditNodeAbstract> hits;
        if (typeKey != null) {
            hits = instancesOfType(typeKey);
        } else if (fieldKey != null) {
            hits = instancesOfField(fieldKey);
        } else {
            return; // not a mappable declaration: keep the left selection
        }
        if (hits.isEmpty()) {
            return; // no instances: keep the left selection
        }
        final JTree left = container.getLeftTree().getTree();
        if (!(left.getModel() instanceof JackTreeModel model)) {
            return;
        }
        final java.util.List<TreePath> paths = new java.util.ArrayList<>();
        for (EditNodeAbstract hit : hits) {
            DefaultMutableTreeNode sw = model.findNodeByIdAndRange(
                    hit.getEditId(), hit.getLeftRange(), hit.getTimesRange());
            if (sw == null) {
                sw = model.findNodeById(hit.getEditId());
            }
            if (sw != null) {
                paths.add(new TreePath(sw.getPath()));
            }
        }
        if (paths.isEmpty()) {
            return;
        }
        currentLeft = hits.get(0);
        currentLefts = hits;
        currentDecl = pendingRightNode; // the clicked node (map key), not the unwrapped value
        syncingSelection = true;
        try {
            left.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
            left.setSelectionPaths(paths.toArray(new TreePath[0]));
            left.scrollPathToVisible(paths.get(0));
        } finally {
            syncingSelection = false;
        }
        container.repaintOverlay();
    }

    /**
     * @return the left node of the current overlay line, or null.
     */
    public EditNodeAbstract getCurrentLeft() {
        return currentLeft;
    }

    /**
     * @return the right declaration node of the current overlay line, or null.
     */
    public EditNodeAbstract getCurrentDecl() {
        return currentDecl;
    }

    /**
     * Computes the overlay line endpoints (instance bounds in the left tree, declaration bounds in
     * the right tree) converted into the given host component's coordinates — the Model mode's
     * counterpart of {@link DependenciesPaneController#linkLineEndpoints}.
     *
     * @param host the overlay host component
     * @return two rectangles (left, right), or null when unavailable
     */
    public java.awt.Rectangle[] modelLineEndpoints(java.awt.Component host) {
        if (currentLeft == null || currentDecl == null) {
            return null;
        }
        final JTree left = container.getLeftTree().getTree();
        final JTree right = container.getRightTree().getTree();
        final java.awt.Rectangle a = labelBoundsOf(left, currentLeft);
        final java.awt.Rectangle b = labelBoundsOf(right, currentDecl);
        if (a == null || b == null) {
            return null;
        }
        return new java.awt.Rectangle[]{
            javax.swing.SwingUtilities.convertRectangle(left, a, host),
            javax.swing.SwingUtilities.convertRectangle(right, b, host)
        };
    }

    private static java.awt.Rectangle labelBoundsOf(JTree tree, EditNodeAbstract node) {
        if (!(tree.getModel() instanceof JackTreeModel model)) {
            return null;
        }
        final DefaultMutableTreeNode swingNode = model.findNodeByIdAndRange(
                node.getEditId(), node.getLeftRange(), node.getTimesRange());
        if (swingNode == null) {
            return null;
        }
        final TreePath path = new TreePath(swingNode.getPath());
        final java.awt.Rectangle row = tree.getPathBounds(path);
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
                return new java.awt.Rectangle(row.x, row.y, Math.min(w, maxW), row.height);
            }
        }
        return row;
    }

    /**
     * Returns all left-tree instance objects of the given type (concept section 7), matched on the
     * descriptor level: {@code getJsonType().getTypeName()} equals the type name - never on node
     * names.
     *
     * @param typeName the type name of the declaration in the model tree
     * @return the matching instance nodes (possibly empty), never null
     */
    public java.util.List<EditNodeAbstract> instancesOfType(String typeName) {
        final java.util.List<EditNodeAbstract> hits = new java.util.ArrayList<>();
        final EditTree left = leftEditTree();
        if (left == null || typeName == null) {
            return hits;
        }
        collectTypeInstances(left.getRoot(), typeName, hits);
        return hits;
    }

    private static void collectTypeInstances(EditNodeAbstract node, String typeName,
            java.util.List<EditNodeAbstract> hits) {
        if (node instanceof EditNodeObject obj && obj.getJsonType() != null
                && typeName.equals(obj.getJsonType().getTypeName())) {
            hits.add(obj);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectTypeInstances(node.getChildAt(i), typeName, hits);
        }
    }

    /**
     * Returns all left-tree instance properties of the given field declaration, matched on the
     * descriptor level: {@code getJsonField().getFieldName()} equals the field name, and when the
     * key carries the owning type ({@code "typeName#fieldName"}), the parent object's
     * {@code getJsonType().getTypeName()} must match too.
     *
     * @param fieldKey {@code "typeName#fieldName"} (or just {@code "fieldName"})
     * @return the matching instance nodes (possibly empty), never null
     */
    public java.util.List<EditNodeAbstract> instancesOfField(String fieldKey) {
        final java.util.List<EditNodeAbstract> hits = new java.util.ArrayList<>();
        final EditTree left = leftEditTree();
        if (left == null || fieldKey == null) {
            return hits;
        }
        final int cut = fieldKey.indexOf('#');
        final String ownerType = cut > 0 ? fieldKey.substring(0, cut) : null;
        final String fieldName = cut > 0 ? fieldKey.substring(cut + 1) : fieldKey;
        collectFieldInstances(left.getRoot(), ownerType, fieldName, hits);
        return hits;
    }

    private static void collectFieldInstances(EditNodeAbstract node, String ownerType, String fieldName,
            java.util.List<EditNodeAbstract> hits) {
        if (node instanceof EditNodeProperty prop && prop.getJsonField() != null
                && fieldName.equals(prop.getJsonField().getFieldName())
                && (ownerType == null || (prop.getParent() instanceof EditNodeObject owner
                        && owner.getJsonType() != null
                        && ownerType.equals(owner.getJsonType().getTypeName())))) {
            hits.add(prop);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectFieldInstances(node.getChildAt(i), ownerType, fieldName, hits);
        }
    }

    private void selectInRight(EditNodeAbstract declaration) {
        final JTree right = container.getRightTree().getTree();
        if (!(right.getModel() instanceof JackTreeModel model)) {
            return;
        }
        DefaultMutableTreeNode sw = model.findNodeByIdAndRange(
                declaration.getEditId(), declaration.getLeftRange(), declaration.getTimesRange());
        if (sw == null) {
            sw = model.findNodeById(declaration.getEditId());
        }
        if (sw == null) {
            return;
        }
        final TreePath path = new TreePath(sw.getPath());
        syncingSelection = true;
        try {
            right.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
            right.setSelectionPath(path);
            right.scrollPathToVisible(path);
        } finally {
            syncingSelection = false;
        }
    }

    /**
     * Loads (or reuses) the description file of the left tree into the right pane.
     *
     * @return true when a model tree is shown; false when the left tree carries no description path.
     */
    public boolean openModelForLeftTree() {
        final EditTree left = leftEditTree();
        if (left != null && left.getModelError() != null) {
            // referenced model description could not be loaded (validation.md §8): show the error
            // state instead of silently falling back to "no description"
            setBanner(" MODEL FEHLER: " + left.getModelError() + " ");
            return false;
        }
        String path = left != null ? left.getDescriptionFilePath() : null;
        File origin = left != null && left.getOriginFile() != null ? new File(left.getOriginFile()) : null;
        if (path == null || path.isBlank()) {
            if (isBundleModelTree(left)) {
                // the left tab IS the bundle's model (a description opened as sub resource: meta
                // descriptor adopted, no file path) - show the file-less model-model in memory
                return openMetaModel();
            }
            if (origin != null && ProjectFileService.BUNDLE_FILE.equals(origin.getName())) {
                // the left tab IS the bundle document (.woodbundle.json) - show the model of the
                // bundle structure itself, not the bundle main's model
                return openBundleModel();
            }
            if (bundle != null) {
                // bundle lane without own file: a sub-resource tab carries no _woodModel of its own -
                // the model description comes from the bundle's main resource
                final EditTree main = bundle.getMainTree();
                if (main != null && main != left) {
                    path = main.getDescriptionFilePath();
                    if (main.getOriginFile() != null) {
                        origin = new File(main.getOriginFile());
                    }
                }
            }
        }
        if (path == null || path.isBlank()) {
            setBanner(" MODEL (keine Description) ");
            return false;
        }
        File descrFile = new File(path);
        if (!descrFile.exists() && origin != null) {
            // relative _woodModel paths resolve against the origin file's directory
            // (same lane as the bundle: jc WoodElementResolver.findDescriptionFile)
            final File resolved = WoodElementResolver.findDescriptionFile(path, origin);
            if (resolved != null) {
                descrFile = resolved;
            }
        }
        if (!descrFile.exists()) {
            setBanner(" MODEL: " + new File(path).getName() + " (nicht gefunden) ");
            return false;
        }
        return openModel(descrFile);
    }

    /**
     * Loads the given description file into the right pane (read-only), reusing the cache when the
     * file is unchanged since the last load.
     *
     * @param descrFile the description file, not null.
     * @return true when the model tree is shown; false on a read/parse error.
     */
    public boolean openModel(File descrFile) {
        try {
            final String key = descrFile.getCanonicalPath();
            final long mtime = descrFile.lastModified();
            final long size = descrFile.length();
            final CachedEntry hit = cache.get(key);
            final EditTree tree;
            if (hit != null && hit.lastModified() == mtime && hit.size() == size) {
                tree = hit.tree();
            } else {
                tree = JsonTreeConverter.fromJsonFile(descrFile);
                cache.put(key, new CachedEntry(mtime, size, tree));
            }
            setModelTree(tree);
            modelFileName = descrFile.getName();
            container.getRightTree().getTree().setModel(new JackTreeModel(tree));
            container.getRightTree().setReadonly(true);
            container.getRightTree().refreshResourceInfo();
            setBanner(" MODEL: " + modelFileName + " ");
            return true;
        } catch (Exception ex) {
            setBanner(" MODEL: " + descrFile.getName() + " (Lesefehler)");
            return false;
        }
    }

    /**
     * @return the currently shown model tree, or null when none was loaded.
     */
    public EditTree getModelTree() {
        return modelTree;
    }

    /**
     * @return the file name of the shown model, or an empty string.
     */
    public String getModelFileName() {
        return modelFileName;
    }

    private void setBanner(String text) {
        final javax.swing.JLabel label = container.getModelBannerLabel();
        if (label != null) {
            label.setText(text);
        }
    }

    /**
     * Tells whether the given left tree is the bundle's model itself: a description opened as a
     * sub resource carries the adopted meta descriptor and no description file path
     * (JsonTreeConverter.adoptMetaDescriptorIfDescription sets the path null).
     *
     * @param left the left tree, may be null
     * @return true when the tree is a bundle sub resource with the meta model adopted
     */
    private boolean isBundleModelTree(EditTree left) {
        if (left == null || bundle == null || left.getDescriptionFilePath() != null
                || left.getJsonModelDescriptor() == null) {
            return false;
        }
        // only a DESCRIPTION sub resource (meta descriptor adopted) counts as the bundle-model tab;
        // a sub with the bundle model adopted from the main (modelName differs) is NOT a description
        // and falls through to the main-description fallback below
        final String metaModelName = JsonModelDescriptorDefinition.getInstance().getModel().getmName();
        if (!metaModelName.equals(left.getJsonModelDescriptor().getModelName())) {
            return false;
        }
        try {
            for (String synonym : bundle.getSortedSynonyms()) {
                if (bundle.findBySynonym(synonym) == left) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            // closed/unreadable bundle - fall through
        }
        return false;
    }

    /**
     * Shows the file-less model-model (the meta description of {@link JsonModelDescriptorDefinition})
     * in the right pane: serialized in memory via {@link JsonObjectWriter} and parsed back into an
     * EditTree - no description file involved.
     *
     * @return true when the meta model tree is shown.
     */
    private boolean openMetaModel() {
        try {
            final JsonModelDescriptorDefinition def = JsonModelDescriptorDefinition.getInstance();
            final JsonModelDescriptor meta = def.getModel().getOrCreateDescriptor();
            final String json = JsonObjectWriter.writeToString(meta, def, def.getRootClass());
            setModelTree(JsonTreeConverter.fromJsonString(json, "meta"));
            modelFileName = "meta-model (in-memory)";
            container.getRightTree().getTree().setModel(new JackTreeModel(modelTree));
            container.getRightTree().setReadonly(true);
            container.getRightTree().refreshResourceInfo();
            setBanner(" MODEL: meta-model (in-memory) ");
            return true;
        } catch (Exception ex) {
            setBanner(" MODEL (Meta-Fehler)");
            return false;
        }
    }

    /**
     * Shows the file-less bundle model (the meta description of {@link WoodProjectDefinition}'s
     * bundle root, i.e. the model that describes {@code .woodbundle.json} itself) in the right
     * pane: serialized in memory via {@link JsonObjectWriter} and parsed back into an EditTree -
     * no description file involved.
     *
     * @return true when the bundle model tree is shown.
     */
    private boolean openBundleModel() {
        try {
            // the bundle model lives in the WoodProject model as bundleRoot (BundleDescriptor class);
            // getOrCreateDescriptor() runs describe() - the generation step, there is no model file
            // on disk. A JsonModelDescriptor instance serializes through the META definition, the
            // same lane as openMetaModel - written against the WoodProject root class the writer
            // emits only an empty root shell.
            final WoodProjectDefinition def = WoodProjectDefinition.getInstance();
            final JsonModelDescriptor bundleModel = def.getModel().getOrCreateDescriptor();
            final JsonModelDescriptorDefinition metaDef = JsonModelDescriptorDefinition.getInstance();
            final String json = JsonObjectWriter.writeToString(bundleModel, metaDef, metaDef.getRootClass());
            setModelTree(JsonTreeConverter.fromJsonString(json, "bundle-model"));
            modelFileName = "bundle-model (in-memory)";
            container.getRightTree().getTree().setModel(new JackTreeModel(modelTree));
            container.getRightTree().setReadonly(true);
            container.getRightTree().refreshResourceInfo();
            setBanner(" MODEL: bundle-model (in-memory) ");
            return true;
        } catch (Exception ex) {
            setBanner(" MODEL (Bundle-Modell-Fehler)");
            return false;
        }
    }

    private EditTree leftEditTree() {
        final JackTreeModel model = container.getLeftTree().getModel();
        return model != null ? model.getEditTree() : null;
    }

    public java.util.List<java.awt.Rectangle[]> modelLinePairs(java.awt.Component host) {
        if (currentDecl == null || currentLefts.isEmpty()) {
            return java.util.List.of();
        }
        final JTree left = container.getLeftTree().getTree();
        final JTree right = container.getRightTree().getTree();
        final java.awt.Rectangle b = labelBoundsOf(right, currentDecl);
        if (b == null) {
            return java.util.List.of();
        }
        final java.awt.Rectangle bHost = javax.swing.SwingUtilities.convertRectangle(right, b, host);
        final java.util.List<java.awt.Rectangle[]> pairs = new java.util.ArrayList<>();
        for (EditNodeAbstract leftNode : currentLefts) {
            final java.awt.Rectangle a = labelBoundsOf(left, leftNode);
            if (a == null) {
                continue;
            }
            pairs.add(new java.awt.Rectangle[]{
                    javax.swing.SwingUtilities.convertRectangle(left, a, host), bHost
            });
            if (pairs.size() >= 100) {
                break;
            }
        }
        return pairs;

    }

    public java.util.List<EditNodeAbstract> getCurrentLefts() {
        return currentLefts;

    }

    private static String childValue(EditNodeAbstract node, String propName) {
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChildAt(i) instanceof EditNodeProperty p && propName.equals(p.getName())) {
                return p.getValue();
            }
        }
        return null;
    }

    private static boolean childExists(EditNodeAbstract node, String propName) {
        for (int i = 0; i < node.getChildCount(); i++) {
            if (node.getChildAt(i) instanceof EditNodeProperty p && propName.equals(p.getName())) {
                return true;
            }
        }
        return false;
    }
}
