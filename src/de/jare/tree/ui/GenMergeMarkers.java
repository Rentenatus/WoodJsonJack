/* <copyright>
 * Copyright (C) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.gen.engine.GenRunReport;
import de.jare.tree.control.listeners.TreeFocusComponent;

import javax.swing.tree.DefaultMutableTreeNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * wjj rendering of a generator {@link GenRunReport} (wjj docs/concepts/generator-as-model.md §6.3):
 * the report becomes validation markers — {@code gen.merge.error} (ERROR), {@code gen.merge.conflict}
 * (WARNING per conflict), {@code gen.merge.additive} (INFO) — anchored on the gen-partition file node
 * when the path resolves to an open swing node, exactly like {@link ValidationMarkerBridge} anchors
 * Lane-C diagnostics. Pure row mapping is {@link #rowsFor}; {@link #toSearchResults} builds the
 * search-result view a marker panel shows.
 *
 * @author Janusch Rentenatus
 */
public final class GenMergeMarkers {

    private GenMergeMarkers() {
    }

    /** the report as marker rows (path + severity + code + message). */
    public static List<GenRunReport.MarkerEntry> rowsFor(GenRunReport report) {
        return report == null ? List.of() : report.toMarkers();
    }

    /**
     * Builds the marker search view of a run report.
     *
     * @param report the generator run report, not null
     * @param pathToSwingNode resolves a report file path (e.g. {@code de/jare/demo/Calc.java}) to the
     *                        open swing node of that file in the gen partition, or null when not open
     * @param source the source editor for navigation, may be null
     * @return the search results with one message per anchored node, never null
     */
    public static SearchResults toSearchResults(GenRunReport report,
            Function<String, DefaultMutableTreeNode> pathToSwingNode, TreeFocusComponent source) {
        final List<GenRunReport.MarkerEntry> rows = rowsFor(report);
        final List<DefaultMutableTreeNode> nodes = new ArrayList<>();
        final Map<Long, String> messages = new HashMap<>();
        if (pathToSwingNode != null) {
            final Set<String> seenPaths = new LinkedHashSet<>();
            for (GenRunReport.MarkerEntry row : rows) {
                if (!seenPaths.add(row.path())) {
                    continue;
                }
                final DefaultMutableTreeNode node = pathToSwingNode.apply(row.path());
                if (node == null) {
                    continue; // file not open in the gen partition: row stays in rowsFor only
                }
                if (!nodes.contains(node)) {
                    nodes.add(node);
                }
            }
            for (GenRunReport.MarkerEntry row : rows) {
                final DefaultMutableTreeNode node = pathToSwingNode.apply(row.path());
                if (node == null || !(node.getUserObject() instanceof EditNode editNode)) {
                    continue;
                }
                messages.merge(editNode.getEditId(),
                        row.severity() + " " + row.code() + ": " + row.message(), (a, b) -> a + "\n" + b);
            }
        }
        return new SearchResults("gen: " + rows.size() + " marker(s)", nodes, source, messages);
    }
}
