/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.tree.control.JackMasterControl;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_ANNOTATION;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_COPY;
import static de.jare.tree.control.listeners.ContentListener.EDIT_CUT;
import static de.jare.tree.control.listeners.ContentListener.EDIT_DELETE_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE_UNDERNEATH;
import static de.jare.tree.control.listeners.ContentListener.EDIT_RENAME_NODE;
import javax.swing.JMenuItem;

/**
 * Shared factory for the edit menu items. The popup ({@link JackEditPopup}) and the main menu ({@link JackMainMenu})
 * used to build identical items with identical labels and command ids by hand - both use this factory now, so label
 * and command wiring live in exactly one place. Enablement stays with the respective menu (popup: selection state,
 * main menu: global state).
 *
 * @author Janusch Rentenatus
 */
public final class EditMenuItems {

    private EditMenuItems() {
        throw new IllegalStateException("Utility class");
    }

    private static JMenuItem item(String label, String commandId, JackMasterControl master, Object trigger) {
        final JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> master.fireContentCommand(commandId, trigger));
        return item;
    }

    /** Copy item firing {@code edit.copy}. */
    public static JMenuItem copy(JackMasterControl master, Object trigger) {
        return item("Copy", EDIT_COPY, master, trigger);
    }

    /** Cut item firing {@code edit.cut}. */
    public static JMenuItem cut(JackMasterControl master, Object trigger) {
        return item("Cut", EDIT_CUT, master, trigger);
    }

    /** Paste-into item firing {@code edit.paste}. */
    public static JMenuItem paste(JackMasterControl master, Object trigger) {
        return item("paste into this node", EDIT_PASTE, master, trigger);
    }

    /** Paste-underneath item firing {@code edit.pasteUnderneath}. */
    public static JMenuItem pasteUnderneath(JackMasterControl master, Object trigger) {
        return item("Paste underneath this node.", EDIT_PASTE_UNDERNEATH, master, trigger);
    }

    /** Delete item firing {@code edit.deleteNode}. */
    public static JMenuItem deleteNode(JackMasterControl master, Object trigger) {
        return item("Delete Node", EDIT_DELETE_NODE, master, trigger);
    }

    /** Rename item firing {@code edit.renameNode}. */
    public static JMenuItem renameNode(JackMasterControl master, Object trigger) {
        return item("Rename Node", EDIT_RENAME_NODE, master, trigger);
    }

    /** Add-node item firing {@code edit.addNode}. */
    public static JMenuItem addNode(JackMasterControl master, Object trigger) {
        return item("Add Node", EDIT_ADD_NODE, master, trigger);
    }

    /** Add-annotation item firing {@code edit.addAnnotation}. */
    public static JMenuItem addAnnotation(JackMasterControl master, Object trigger) {
        return item("Add Annotation", EDIT_ADD_ANNOTATION, master, trigger);
    }
}
