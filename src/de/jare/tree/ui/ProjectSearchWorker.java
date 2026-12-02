/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.jsoncasted.lang.JsonNode;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.model.JackTreeModel;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import javax.swing.SwingWorker;
import javax.swing.tree.DefaultMutableTreeNode;

/**
 * Background worker of the project-wide search (concept docs/koncepts/CONCEPT_SearchScopes.md §4):
 * iterates the project's JSON files; files with an open tab are searched live (their edits
 * included), closed files via a transient parse-DOM scan (the DOM is discarded after the file —
 * no EditTree, no sidecar). Hits are collected and published row by row; the result table is
 * refreshed once when the worker is done (process() is a no-op by design), progress is reported
 * per file, and the worker can be cancelled between files. Dedup by canonical file path: an open
 * tab wins over the file scan.
 *
 * @author Janusch Rentenatus
 */
public class ProjectSearchWorker extends SwingWorker<List<SearchResultItem>, SearchResultItem> {

    /** Max number of files scanned in one project search (rest is logged, not searched). */
    public static final int MAX_FILES = 2000;
    /** Max total bytes scanned in one project search. */
    public static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;

    private final SearchToolbar.SearchCriteria criteria;
    private final List<File> files;
    private final Function<File, TreeFocusComponent> openTabLookup;
    private final BiFunction<JackTreeModel, SearchToolbar.SearchCriteria, List<DefaultMutableTreeNode>> treeSearch;
    private final Consumer<List<SearchResultItem>> doneListener;
    private final IntConsumer progressCallback;

    /**
     * Creates the worker.
     *
     * @param criteria the search criteria
     * @param files the project files (already capped/ordered by the caller)
     * @param openTabLookup canonical file to open editor (dedup + live scan), may return null
     * @param treeSearch node search over a swing model (the toolbar's)
     * @param doneListener called on the EDT with all collected items when done/cancelled
     * @param progressCallback called with the number of processed files
     */
    public ProjectSearchWorker(SearchToolbar.SearchCriteria criteria, List<File> files,
            Function<File, TreeFocusComponent> openTabLookup,
            BiFunction<JackTreeModel, SearchToolbar.SearchCriteria, List<DefaultMutableTreeNode>> treeSearch,
            Consumer<List<SearchResultItem>> doneListener, IntConsumer progressCallback) {
        this.criteria = criteria;
        this.files = files;
        this.openTabLookup = openTabLookup;
        this.treeSearch = treeSearch;
        this.doneListener = doneListener;
        this.progressCallback = progressCallback;
    }

    @Override
    protected List<SearchResultItem> doInBackground() {
        final List<SearchResultItem> all = new ArrayList<>();
        final Set<String> seenCanonical = new LinkedHashSet<>();
        long totalBytes = 0;
        int done = 0;
        int scanned = 0;
        for (File file : files) {
            if (isCancelled()) {
                break;
            }
            done++;
            if (progressCallback != null) {
                progressCallback.accept(done);
            }
            if (scanned >= MAX_FILES || totalBytes > MAX_TOTAL_BYTES) {
                continue;
            }
            final String canonical;
            try {
                canonical = file.getCanonicalPath();
            } catch (Exception e) {
                continue;
            }
            if (!seenCanonical.add(canonical)) {
                continue; // dedup: same file twice in the project
            }
            scanned++;
            totalBytes += file.length();
            // open tab wins: search the live model (with unsaved edits)
            final TreeFocusComponent editor = openTabLookup != null ? openTabLookup.apply(file) : null;
            if (editor != null && editor.getModel() != null) {
                for (DefaultMutableTreeNode node : treeSearch.apply(editor.getModel(), criteria)) {
                    final SearchResultItem item = new SearchResultItem(node, "", editor, file, null);
                    all.add(item);
                    publish(item);
                }
                continue;
            }
            // closed file: transient DOM scan, DOM discarded afterwards
            if (!file.isFile() || !file.getName().endsWith(".json")) {
                continue;
            }
            try {
                final JsonNode root = JsonParserService.parse(file, JsonDebugLevel.SIMPLE).getRoot();
                final List<String> path = new ArrayList<>();
                scanDom(root, path, file, all);
            } catch (Exception ignored) {
                // unreadable/invalid JSON file: not a hit, keep scanning
            }
        }
        return all;
    }

    @Override
    protected void process(List<SearchResultItem> chunks) {
        // rows are already in the result list; the table refresh happens in done()
    }

    @Override
    protected void done() {
        if (doneListener == null) {
            return;
        }
        try {
            doneListener.accept(get());
        } catch (Exception e) {
            doneListener.accept(List.of());
        }
    }

    /**
     * Walks the parse DOM and collects hits as file items (node=null, jsonPath set). Matching:
     * name = member key, value = scalar text, type = {@code _class} member; wildcards as in the
     * tree search.
     */
    private void scanDom(JsonNode node, List<String> path, File file, List<SearchResultItem> out) {
        if (node == null || isCancelled()) {
            return;
        }
        final String key = node.getMemberKey();
        if (key != null && !key.isEmpty()) {
            path.add(key);
            if (matches(node, key)) {
                out.add(new SearchResultItem(null, "", null, file, List.copyOf(path)));
            }
        }
        if (node.isObject()) {
            final Map<String, JsonNode> values = node.asObjectValues();
            if (values != null) {
                for (Map.Entry<String, JsonNode> e : values.entrySet()) {
                    scanDom(e.getValue(), path, file, out);
                }
            }
        } else if (node.asArray() != null) {
            int i = 0;
            for (JsonNode child : node.asArray()) {
                scanDom(child, path, file, out);
                i++;
            }
        }
        if (key != null && !key.isEmpty()) {
            path.remove(path.size() - 1);
        }
    }

    private boolean matches(JsonNode node, String key) {
        boolean ok = true;
        if (ok && criteria.hasNameFilter()) {
            ok = SearchToolbar.matchesWildcard(key, criteria.getNameText());
        }
        if (ok && criteria.hasValueFilter()) {
            final String value = node.isObject() || node.asArray() != null ? null : node.asText();
            ok = value != null && SearchToolbar.matchesWildcard(value, criteria.getValueText());
        }
        if (ok && criteria.hasTypeKeyFilter()) {
            String className = null;
            if (node.isObject() && node.asObjectValues() != null) {
                final JsonNode cls = node.asObjectValues().get("_class");
                className = cls != null ? cls.asText() : null;
            }
            ok = className != null && className.equals(criteria.getTypeKey());
        }
        // editStatus has no meaning for a closed file's DOM
        return ok;
    }
}
