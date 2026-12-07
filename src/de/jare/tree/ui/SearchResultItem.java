/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.tree.control.listeners.TreeFocusComponent;
import java.io.File;
import java.util.List;
import javax.swing.tree.DefaultMutableTreeNode;

/**
 * One row of a {@link SearchResults} list (concept docs/concepts/CONCEPT_SearchScopes.md §2):
 * the matching swing node plus its per-row navigation target and message. The per-row fields
 * override the result-wide defaults — fallback chain: item.source, else results.defaultSource;
 * item.file + item.jsonPath for hits in not-yet-open files.
 *
 * @author Janusch Rentenatus
 */
public class SearchResultItem {

    private final DefaultMutableTreeNode node;
    private final String message;
    private final TreeFocusComponent source;
    private final File file;
    private final List<String> jsonPath;

    /**
     * Creates a plain hit (node only, inherits the result-wide default source).
     *
     * @param node the matching swing node
     */
    public SearchResultItem(DefaultMutableTreeNode node) {
        this(node, "", null, null, null);
    }

    /**
     * Creates a full hit.
     *
     * @param node the matching swing node (may be null for pure file hits)
     * @param message the message column text (validation diagnostic etc.), empty for plain searches
     * @param source the editor this row navigates to, or null to inherit the result-wide default
     * @param file the file this row belongs to (multi-scope searches), or null
     * @param jsonPath the member-key path inside the file for file hits, or null
     */
    public SearchResultItem(DefaultMutableTreeNode node, String message, TreeFocusComponent source,
            File file, List<String> jsonPath) {
        this.node = node;
        this.message = message != null ? message : "";
        this.source = source;
        this.file = file;
        this.jsonPath = jsonPath;
    }

    /**
     * @return the matching swing node, may be null for pure file hits
     */
    public DefaultMutableTreeNode getNode() {
        return node;
    }

    /**
     * @return the message column text, never null
     */
    public String getMessage() {
        return message;
    }

    /**
     * @return the row's own source editor, or null to inherit the result-wide default
     */
    public TreeFocusComponent getSource() {
        return source;
    }

    /**
     * @return the file of a multi-scope hit, or null
     */
    public File getFile() {
        return file;
    }

    /**
     * @return the member-key path for file hits, or null
     */
    public List<String> getJsonPath() {
        return jsonPath;
    }
}
