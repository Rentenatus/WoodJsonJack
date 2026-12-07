/*
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.tree.control.listeners.TreeFocusComponent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.tree.DefaultMutableTreeNode;

/**
 * Immutable container for search results, including the search text/description
 * and the matching tree nodes. Optionally carries one message per result node
 * (concept docs/concepts/CONCEPT_ValidationMarkers.md §2) - validation runs put
 * their diagnostics there, plain text searches leave it empty; the result panel
 * renders it as the "Message" column.
 */
public class SearchResults {

    private final String searchText;
    private final List<SearchResultItem> items;
    private final Instant timestamp;
    private final TreeFocusComponent source;

    /**
     * Creates a new SearchResults instance from plain nodes; every row inherits the given
     * source as its navigation target (concept CONCEPT_SearchScopes.md §2 fallback chain).
     *
     * @param searchText descriptive text of the search criteria
     * @param results the list of matching tree nodes (defensive copy will be
     * created)
     * @param source the TreeFocusComponent that was searched (the editor
     * context)
     */
    public SearchResults(String searchText, List<DefaultMutableTreeNode> results, TreeFocusComponent source) {
        this.searchText = searchText != null ? searchText : "";
        this.items = new ArrayList<>();
        if (results != null) {
            for (DefaultMutableTreeNode node : results) {
                this.items.add(new SearchResultItem(node));
            }
        }
        this.timestamp = Instant.now();
        this.source = source;
    }

    /**
     * Creates a new SearchResults instance with one message per result node.
     *
     * @param searchText descriptive text of the search criteria
     * @param results the list of matching tree nodes (defensive copy will be
     * created)
     * @param source the TreeFocusComponent that was searched (the editor
     * context)
     * @param messagesByEditId optional message per node edit id (e.g. the
     * diagnostic text of a validation marker), may be null
     */
    public SearchResults(String searchText, List<DefaultMutableTreeNode> results, TreeFocusComponent source,
            Map<Long, String> messagesByEditId) {
        this.searchText = searchText != null ? searchText : "";
        this.items = new ArrayList<>();
        if (results != null) {
            for (DefaultMutableTreeNode node : results) {
                final String message = messagesByEditId != null && node != null
                        && node.getUserObject() instanceof EditNode editNode
                        ? messagesByEditId.get(editNode.getEditId()) : null;
                this.items.add(new SearchResultItem(node, message != null ? message : "", null, null, null));
            }
        }
        this.timestamp = Instant.now();
        this.source = source;
    }

    /**
     * Creates a SearchResults from per-row items (multi-scope searches).
     *
     * @param searchText descriptive text of the search
     * @param items the result rows (defensive copy)
     * @param defaultSource the fallback source for rows without their own source
     */
    private SearchResults(String searchText, List<SearchResultItem> items, TreeFocusComponent defaultSource, boolean itemsCtor) {
        this.searchText = searchText != null ? searchText : "";
        this.items = items != null ? new ArrayList<>(items) : new ArrayList<>();
        this.timestamp = Instant.now();
        this.source = defaultSource;
    }

    /**
     * Creates a SearchResults from per-row items (multi-scope searches).
     *
     * @param searchText descriptive text of the search
     * @param items the result rows (defensive copy)
     * @param defaultSource the fallback source for rows without their own source
     * @return the results
     */
    public static SearchResults ofItems(String searchText, List<SearchResultItem> items,
            TreeFocusComponent defaultSource) {
        return new SearchResults(searchText, items, defaultSource, true);
    }

    /**
     * Returns the result rows. The returned list is unmodifiable.
     *
     * @return the items, never null
     */
    public List<SearchResultItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    /**
     * Returns the matching nodes in row order (compatibility view over the items).
     *
     * @return unmodifiable list of nodes, never null; may contain {@code null} entries — pure
     * file hits (project-wide search) carry no swing node, only file + jsonPath on their item
     */
    public List<DefaultMutableTreeNode> getResults() {
        final List<DefaultMutableTreeNode> nodes = new ArrayList<>(items.size());
        for (SearchResultItem item : items) {
            nodes.add(item.getNode());
        }
        return Collections.unmodifiableList(nodes);
    }

    /**
     * Returns the item of the given node, or null.
     *
     * @param node the result node
     * @return the item, or null
     */
    public SearchResultItem getItemFor(DefaultMutableTreeNode node) {
        for (SearchResultItem item : items) {
            if (item.getNode() == node) {
                return item;
            }
        }
        return null;
    }

    /**
     * Returns the message attached to the given node (e.g. its validation
     * diagnostic), or an empty string when none.
     *
     * @param node the result node
     * @return the message, never null
     */
    public String getMessageFor(EditNode node) {
        if (node == null) {
            return "";
        }
        for (SearchResultItem item : items) {
            if (item.getNode() != null && item.getNode().getUserObject() == node) {
                return item.getMessage();
            }
        }
        return "";
    }

    /**
     * Returns the descriptive search text.
     *
     * @return
     */
    public String getSearchText() {
        return searchText;
    }

    /**
     * Returns the number of matching results.
     *
     * @return
     */
    public int getResultCount() {
        return items.size();
    }

    /**
     * Returns whether there are any results.
     *
     * @return
     */
    public boolean hasResults() {
        return !items.isEmpty();
    }

    /**
     * Returns the timestamp when this search was performed.
     *
     * @return
     */
    public Instant getTimestamp() {
        return timestamp;
    }

    /**
     * Returns the TreeFocusComponent that was the source of this search.This
     * allows tracking which editor context the results belong to. From the
     * TreeFocusComponent, you can access the EditTree via
     * getModel().getEditTree().
     *
     * @return
     */
    public TreeFocusComponent getSource() {
        return source;
    }

    @Override
    public String toString() {
        return searchText + " (" + items.size() + " results)";
    }
}
