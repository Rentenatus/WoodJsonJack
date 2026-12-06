/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
import java.awt.Frame;
import java.util.function.Consumer;

/**
 * Shared opener for the {@link JsonJackAttrDetailDialog} ("Attribute Detail" mask). The Attributes pane and the
 * Object/Fields pane used to carry identical copies of these two methods - both delegate here now. The node is
 * shown with its display name (editString text, e.g. "map::&lt;size&gt;" for map containers) and its path, so the
 * dialog never diverges from the tree labels.
 *
 * @author Janusch Rentenatus
 */
public final class DetailDialogs {

    private DetailDialogs() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Opens the read-only descriptor info dialog (verbose JsonFieldDescriptor/JsonTypeDescriptor text of a row).
     *
     * @param owner the parent window
     * @param node the currently shown node (may be null)
     * @param rowLabel the attribute name of the row (first column value)
     * @param text the descriptor text, null becomes empty
     */
    public static void openDescriptorInfo(Frame owner, EditNode node, String rowLabel, String text) {
        final JsonJackAttrDetailDialog dialog = new JsonJackAttrDetailDialog(
                owner, JsonJackNodePaths.displayNameOf(node), JsonJackNodePaths.buildNodePath(node),
                "", rowLabel == null ? "" : rowLabel, text == null ? "" : text, false, null);
        dialog.setVisible(true);
    }

    /**
     * Opens the attribute detail dialog for a row: name, value and type of the attribute, writable when editable.
     *
     * @param owner the parent window
     * @param node the currently shown node (may be null)
     * @param attrType the type of the attribute
     * @param attrName the name of the attribute
     * @param value the value of the attribute
     * @param editable whether the value is editable
     * @param onAccept callback with the edited value on "Accept", may be null when not editable
     */
    public static void openAttrDetail(Frame owner, EditNode node, String attrType, String attrName,
            String value, boolean editable, Consumer<String> onAccept) {
        final JsonJackAttrDetailDialog dialog = new JsonJackAttrDetailDialog(
                owner, JsonJackNodePaths.displayNameOf(node), JsonJackNodePaths.buildNodePath(node),
                attrType == null ? "" : attrType, attrName == null ? "" : attrName,
                value == null ? "" : value, editable, onAccept);
        dialog.setVisible(true);
    }
}
