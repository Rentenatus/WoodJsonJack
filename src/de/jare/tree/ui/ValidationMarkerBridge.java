/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.validation.EditNodeDiagnostic;
import de.jare.jsoncasted.model.descriptor.JsonModelDescriptor;
import de.jare.jsoncasted.validation.descriptor.DescriptorValidationDiagnostic;
import de.jare.jsoncasted.editor.core.validation.EditValidationResult;
import de.jare.jsoncasted.editor.core.validation.EditValidationRunner;
import de.jare.jsoncasted.editor.events.HistoryEvent;
import de.jare.jsoncasted.editor.events.HistoryListener;
import de.jare.jsoncasted.editor.events.HistoryManager;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.model.JackTreeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.swing.Timer;
import javax.swing.tree.DefaultMutableTreeNode;

/**
 * Bridge between the edit layer's validation engine and the search result view (concept
 * docs/concepts/validation-markers.md): validation markers ARE a search result view -
 * the "query" is "has diagnostic", the rows carry the diagnostic in the Message column, and a
 * click navigates to the node (via the existing {@code selectNodeInTree} rails, including the
 * tab switch for bundle tabs).
 *
 * <p>Revalidation is debounced ({@link #DEFAULT_REVALIDATE_DELAY_MS}) and triggered by history
 * events of the tabs (CMD_EXECUTED/UNDONE/REDONE). The edited tab is resolved from the event's
 * source history via {@link #setSourceResolver} (wired by WoodWindow), so events of background
 * tabs (e.g. bundle change propagation) validate their own tree; fallback is the active editor.
 * Cross-provider links that the bundle can resolve ({@link EditBundle#resolveLink}) are filtered
 * out of the tree-local {@code woodlink.dangling} diagnostics - they are not dangling on session
 * level.</p>
 *
 * @author Janusch Rentenatus
 */
public class ValidationMarkerBridge implements HistoryListener {

    /** Default debounce before a tree is revalidated after a history event. */
    public static final int DEFAULT_REVALIDATE_DELAY_MS = 1000;

    /** Diagnostic code of the wood link validator for unresolvable link targets. */
    public static final String WOODLINK_DANGLING = "woodlink.dangling";

    private final JackMasterControl master;
    private final EditValidationRunner runner = new EditValidationRunner();
    private final List<SearchToolbar.SearchListener> listeners = new ArrayList<>();
    private Function<HistoryManager, TreeFocusComponent> sourceResolver;
    private EditBundle bundle;
    private int revalidateDelayMs = DEFAULT_REVALIDATE_DELAY_MS;
    private Timer debounceTimer;
    private TreeFocusComponent pendingSource;

    /**
     * Creates the bridge with the core validator set.
     *
     * @param master the master control (editor lookup), may be null in tests
     */
    public ValidationMarkerBridge(JackMasterControl master) {
        this.master = master;
        // the runner constructor already registers the CoreEditValidatorContributor
    }

    /**
     * Sets the session bundle used to filter bundle-resolvable dangling links.
     *
     * @param bundle the open edit bundle, or null
     */
    public void setBundle(EditBundle bundle) {
        this.bundle = bundle;
    }

    /**
     * Sets the resolver from a history event's source ({@link HistoryEvent#getSource()}) to the
     * tab editor owning that history. Wired by WoodWindow; when unset or unresolved, the active
     * editor is used as fallback.
     *
     * @param sourceResolver history manager to editor, may return null
     */
    public void setSourceResolver(Function<HistoryManager, TreeFocusComponent> sourceResolver) {
        this.sourceResolver = sourceResolver;
    }

    /**
     * Sets the debounce delay for revalidation after history events.
     *
     * @param revalidateDelayMs delay in ms
     */
    public void setRevalidateDelayMs(int revalidateDelayMs) {
        this.revalidateDelayMs = Math.max(0, revalidateDelayMs);
    }

    /**
     * Adds a listener that receives the validation results (same seam as search results).
     *
     * @param listener the listener
     */
    public void addSearchListener(SearchToolbar.SearchListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    // ---- HistoryListener: revalidate the edited tree, debounced ----

    @Override
    public void onAction(HistoryEvent event) {
        final HistoryEvent.ChangeType type = event.getChangeType();
        if (type != HistoryEvent.ChangeType.CMD_EXECUTED
                && type != HistoryEvent.ChangeType.CMD_UNDONE
                && type != HistoryEvent.ChangeType.CMD_REDONE) {
            return;
        }
        TreeFocusComponent editor = sourceResolver != null ? sourceResolver.apply(event.getSource()) : null;
        if (editor == null && master != null && master.getActiveEditor() instanceof TreeFocusComponent active) {
            editor = active;
        }
        if (editor != null) {
            scheduleValidate(editor);
        }
    }

    @Override
    public void onClear(HistoryEvent event) {
        // history cleared: nothing to revalidate from the event itself
    }

    /**
     * Schedules a debounced validation of the given editor's tree.
     *
     * @param editor the editor whose tree changed
     */
    public void scheduleValidate(TreeFocusComponent editor) {
        pendingSource = editor;
        if (debounceTimer == null) {
            debounceTimer = new Timer(revalidateDelayMs, e -> validateNow());
        }
        debounceTimer.setDelay(revalidateDelayMs);
        debounceTimer.setRepeats(false);
        debounceTimer.restart();
    }

    /**
     * Forces a pending validation immediately (tests).
     */
    public void flush() {
        if (debounceTimer != null) {
            debounceTimer.stop();
        }
        validateNow();
    }

    /**
     * Validates the pending (or given) editor's tree and fires the result to the listeners.
     *
     * @param editor the editor to validate now, or null to use the pending one
     * @return the search results built from the diagnostics, or null when nothing to validate
     */
    public SearchResults validateNow(TreeFocusComponent editor) {
        final TreeFocusComponent source = editor != null ? editor : pendingSource;
        pendingSource = null;
        if (source == null || !(source.getTree().getModel() instanceof JackTreeModel model)) {
            return null;
        }
        final SearchResults results = validateTree(model.getEditTree(), model, source, bundle);
        for (SearchToolbar.SearchListener listener : listeners) {
            listener.onSearch(null, results);
        }
        return results;
    }

    private void validateNow() {
        validateNow(null);
    }

    /**
     * Runs the validation engine on the given tree and builds the marker result view:
     * one row per diagnostic source node, the diagnostic text in the Message column.
     * Bundle-resolvable dangling links are filtered (they are no markers on session level).
     *
     * @param tree the edit tree to validate
     * @param model the tree's swing model (node lookup), may be null (then rows carry no swing node)
     * @param source the source editor for navigation
     * @param sessionBundle the open bundle for dangling-filtering, or null
     * @return the search results with messages, never null
     */
    public static SearchResults validateTree(EditTree tree, JackTreeModel model, TreeFocusComponent source,
            EditBundle sessionBundle) {
        // the runner constructor already registers the CoreEditValidatorContributor
        final EditValidationRunner r = new EditValidationRunner();
        final EditValidationResult result = r.validate(tree, tree != null ? tree.getJsonModelDescriptor() : null);

        final List<DefaultMutableTreeNode> nodes = new ArrayList<>();
        final Map<Long, String> messages = new HashMap<>();
        int errors = 0;
        int warnings = 0;
        int infos = 0;
        if (result != null) {
            for (EditNodeDiagnostic d : result.getDiagnostics()) {
                if (isBundleResolvableDangling(d, sessionBundle)) {
                    continue;
                }
                switch (d.getSeverity()) {
                    case ERROR -> errors++;
                    case WARNING -> warnings++;
                    case INFO -> infos++;
                    default -> { }
                }
                final EditNode sourceNode = d.getSourceNode();
                if (sourceNode == null) {
                    continue;
                }
                if (model != null) {
                    // a compacted link leaf has no own row - anchor on its parent property row
                    final DefaultMutableTreeNode swingNode = sourceNode instanceof EditNodeAbstract abs
                            ? JackTreeModel.swingAnchorOf(model, abs) : null;
                    if (swingNode != null) {
                        if (!nodes.contains(swingNode)) {
                            nodes.add(swingNode);
                        }
                        // the message keys on the ANCHOR row, so the result panel finds it there
                        final Object anchorUser = swingNode.getUserObject();
                        final long anchorId = anchorUser instanceof EditNode en ? en.getEditId() : sourceNode.getEditId();
                        messages.merge(anchorId,
                                d.getSeverity() + " " + d.getCode() + ": " + d.getMessage(), (a, b) -> a + "\n" + b);
                    } else {
                        messages.merge(sourceNode.getEditId(),
                                d.getSeverity() + " " + d.getCode() + ": " + d.getMessage(), (a, b) -> a + "\n" + b);
                    }
                } else {
                    messages.merge(sourceNode.getEditId(),
                            d.getSeverity() + " " + d.getCode() + ": " + d.getMessage(), (a, b) -> a + "\n" + b);
                }
            }
        }
        // model load error state (validation.md §8): a referenced but unloadable model description
        // parses model-less (no parse mode), but must surface as an ERROR marker on the root
        final String modelError = tree != null ? tree.getModelError() : null;
        if (modelError != null && model != null && model.getRoot() instanceof DefaultMutableTreeNode rootNode) {
            errors++;
            if (!nodes.contains(rootNode)) {
                nodes.add(rootNode);
            }
            final Object anchorUser = rootNode.getUserObject();
            final long anchorId = anchorUser instanceof EditNode en ? en.getEditId() : -1L;
            messages.merge(anchorId, "ERROR model.load.error: " + modelError, (a, b) -> a + "\n" + b);
        }
        // Lane C (validation.md §4): merge the model-description diagnostics that the load rail
        // (jce JsonTreeConverter.loadDescriptor) ran over the adopted descriptor into the markers
        final JsonModelDescriptor desc = tree != null ? tree.getJsonModelDescriptor() : null;
        if (desc != null && desc.getLastValidation() != null) {
            for (DescriptorValidationDiagnostic d : desc.getLastValidation().getDiagnostics()) {
                switch (d.getSeverity()) {
                    case ERROR -> errors++;
                    case WARNING -> warnings++;
                    case INFO -> infos++;
                    default -> { }
                }
                final DefaultMutableTreeNode anchor = anchorForDescriptorSource(model, d.getSource());
                if (anchor == null) {
                    continue;
                }
                if (!nodes.contains(anchor)) {
                    nodes.add(anchor);
                }
                final Object anchorUser = anchor.getUserObject();
                final long anchorId = anchorUser instanceof EditNode en ? en.getEditId() : -1L;
                messages.merge(anchorId,
                        d.getSeverity() + " " + d.getCode() + ": " + d.getMessage(), (a, b) -> a + "\n" + b);
            }
        }
        final String label = "Validation: " + errors + " errors, " + warnings + " warnings, " + infos + " infos";
        return new SearchResults(label, nodes, source, messages);
    }

    /**
     * Maps a Lane-C diagnostic source (descriptor object) to the swing node of the model tree that
     * carries it: type descriptors anchor on their {@code EditNodeObject}, field descriptors on
     * their {@code EditNodeProperty}, model-level diagnostics on the root.
     *
     * @param model the tree's swing model, may be null
     * @param source the diagnostic source (JsonModelDescriptor/JsonTypeDescriptor/JsonFieldDescriptor)
     * @return the anchor node, or null when no node carries the source
     */
    private static DefaultMutableTreeNode anchorForDescriptorSource(JackTreeModel model, Object source) {
        if (model == null) {
            return null;
        }
        final Object root = model.getRoot();
        if (!(root instanceof DefaultMutableTreeNode rootNode)) {
            return null;
        }
        if (source instanceof JsonModelDescriptor) {
            return rootNode;
        }
        final var en = rootNode.depthFirstEnumeration();
        while (en.hasMoreElements()) {
            final Object n = en.nextElement();
            if (!(n instanceof DefaultMutableTreeNode node)) {
                continue;
            }
            final Object user = node.getUserObject();
            if (source instanceof de.jare.jsoncasted.model.descriptor.JsonTypeDescriptor td
                    && user instanceof EditNodeObject eno && eno.getJsonType() == td) {
                return node;
            }
            if (source instanceof de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor fd
                    && user instanceof EditNodeProperty enp && enp.getJsonField() == fd) {
                return node;
            }
        }
        return null;
    }

    /**
     * A tree-local {@code woodlink.dangling} diagnostic is no marker when the link resolves on
     * session level (the bundle's shared trees) - the validator works tree-local by design.
     */
    private static boolean isBundleResolvableDangling(EditNodeDiagnostic d, EditBundle sessionBundle) {
        if (sessionBundle == null || !WOODLINK_DANGLING.equals(d.getCode())) {
            return false;
        }
        final EditNode sourceNode = d.getSourceNode();
        final String link = sourceNode instanceof EditNodeAbstract a ? a.getLinkTarget() : null;
        return link != null && !link.isEmpty() && sessionBundle.resolveLink(link) != null;
    }

    /**
     * Groups diagnostics per source node (for a later tree decoration by severity).
     *
     * @param result the validation result
     * @return map source node to its diagnostics, never null
     */
    public static Map<EditNode, List<EditNodeDiagnostic>> byNode(EditValidationResult result) {
        final Map<EditNode, List<EditNodeDiagnostic>> map = new LinkedHashMap<>();
        if (result != null) {
            for (EditNodeDiagnostic d : result.getDiagnostics()) {
                if (d.getSourceNode() != null) {
                    map.computeIfAbsent(d.getSourceNode(), k -> new ArrayList<>()).add(d);
                }
            }
        }
        return map;
    }
}
