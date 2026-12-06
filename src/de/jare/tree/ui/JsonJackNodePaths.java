/* <copyright>
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditStringEvaluator;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the display path of an edit node.
 */
public final class JsonJackNodePaths {

    private JsonJackNodePaths() {
    }

    /**
     * The display name of a node: for object nodes the editString display text of their type (e.g. a
     * describedTypes entry shows its typeName, a map container "map::&lt;size&gt;"), falling back to the plain
     * node name; for all other nodes the plain name.
     *
     * @param node the node, may be null
     * @return the display name, or an empty string when the node is null
     */
    public static String displayNameOf(EditNode node) {
        if (node == null) {
            return "";
        }
        if (node instanceof EditNodeObject obj) {
            final String text = EditStringEvaluator.displayText(obj);
            if (text != null && !text.isBlank()) {
                return text;
            }
        }
        return node.getName() == null ? "" : node.getName();
    }

    /**
     * Builds the path of a node by concatenating the names upwards from
     * the node to the roots (format: "a > b > c").
     *
     * @param node the node
     * @return the path, or an empty string when the node is null
     */
    public static String buildNodePath(EditNode node) {
        if (node == null) {
            return "";
        }
        List<String> names = new ArrayList<>();
        EditNode current = node;
        while (current != null) {
            names.add(displayNameOf(current));
            current = current.getParent();
        }
        StringBuilder sb = new StringBuilder();
        for (int i = names.size() - 1; i >= 0; i--) {
            if (sb.length() > 0) {
                sb.append(" > ");
            }
            sb.append(names.get(i));
        }
        return sb.toString();
    }
}
