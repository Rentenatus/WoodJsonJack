/* <copyright>
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.control.model;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditNodePropertyArr;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import javax.swing.tree.DefaultMutableTreeNode;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * Link-leaf compaction at the swing layer (feature/link-leaf-compact): a link object child of a plain
 * property node has no own swing row - the property row renders the link inline. Array elements are never
 * compacted, links inside arrays keep their rows. The EditTree itself is untouched.
 *
 * @author Janusch Rentenatus
 */
public class LinkLeafCompactNGTest {

    private static final String JSON = """
            {
              "_woodObjectId": 1,
              "name": "root",
              "settings": { "_woodLink": "this::1" },
              "list": [ { "_woodLink": "this::1" }, 5 ]
            }
            """;

    private EditTree editTree() throws Exception {
        return JsonTreeConverter.fromJsonString(JSON, "test");
    }

    private static DefaultMutableTreeNode childByName(DefaultMutableTreeNode parent, String name) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            DefaultMutableTreeNode c = (DefaultMutableTreeNode) parent.getChildAt(i);
            if (c.getUserObject() instanceof EditNode e && name.equals(e.getName())) {
                return c;
            }
        }
        return null;
    }

    @Test
    public void linkLeafUnderPropertyHasNoSwingRow() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();

        DefaultMutableTreeNode settings = childByName(root, "settings");
        assertNotNull(settings, "property row 'settings' exists");
        assertEquals(settings.getChildCount(), 0,
                "the link object child of the property is compacted away in the swing tree");
        // ... but the EditTree still carries it (model invariant untouched)
        EditNode prop = (EditNode) settings.getUserObject();
        assertEquals(prop.getChildCount(), 1);
        assertTrue(((EditNodeObject) prop.getChildAt(0)).isLinkReference());
    }

    @Test
    public void linkElementsInsideArraysKeepTheirRows() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();

        DefaultMutableTreeNode list = childByName(root, "list");
        assertNotNull(list);
        // array elements are direct children of the array property - none of them is compacted
        assertEquals(list.getChildCount(), 2, "array elements are never compacted, link element keeps its row");
    }

    @Test
    public void isHiddenLinkLeafOnlyForPlainPropertyParent() throws Exception {
        EditTree tree = editTree();
        EditNode root = tree.getRoot();
        EditNode settingsProp = null, listProp = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            EditNode c = root.getChildAt(i);
            if ("settings".equals(c.getName())) {
                settingsProp = c;
            }
            if ("list".equals(c.getName())) {
                listProp = c;
            }
        }
        assertNotNull(settingsProp);
        assertNotNull(listProp);
        EditNode linkObj = settingsProp.getChildAt(0);
        EditNode arrLinkElement = listProp.getChildAt(0);      // link object as array element

        assertTrue(JackTreeModel.isHiddenLinkLeaf(settingsProp, linkObj));
        assertFalse(JackTreeModel.isHiddenLinkLeaf(listProp, arrLinkElement),
                "array elements are never hidden (parent property has type ARRAY)");
        assertFalse(JackTreeModel.isHiddenLinkLeaf(root, settingsProp),
                "the property row itself is never hidden");
    }

    @Test
    public void swingAnchorOfMapsLinkLeafToPropertyRow() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        EditNode root = tree.getRoot();
        EditNode settingsProp = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            if ("settings".equals(root.getChildAt(i).getName())) {
                settingsProp = root.getChildAt(i);
            }
        }
        EditNode linkObj = settingsProp.getChildAt(0);

        DefaultMutableTreeNode anchor = JackTreeModel.swingAnchorOf(model, (de.jare.jsoncasted.editor.core.EditNodeAbstract) linkObj);
        assertNotNull(anchor, "link leaf resolves to an anchor");
        assertSame(anchor.getUserObject(), settingsProp, "anchor is the parent property row");

        DefaultMutableTreeNode selfAnchor = JackTreeModel.swingAnchorOf(model, (de.jare.jsoncasted.editor.core.EditNodeAbstract) settingsProp);
        assertSame(selfAnchor.getUserObject(), settingsProp, "normal nodes anchor on themselves");
    }

    @Test
    public void resolveChildIndexCountsOnlyVisibleRows() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        EditNode root = tree.getRoot();
        EditNode nameProp = null, settingsProp = null, listProp = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            EditNode c = root.getChildAt(i);
            switch (c.getName()) {
                case "name" -> nameProp = c;
                case "settings" -> settingsProp = c;
                case "list" -> listProp = c;
                default -> { }
            }
        }
        // swing order: name(0), settings(1), list(2) - settings' link child has no row, but that
        // does not shift root indices; the property's own children would be affected
        assertEquals(model.resolveChildIndex(root, nameProp), 0);
        assertEquals(model.resolveChildIndex(root, settingsProp), 1);
        assertEquals(model.resolveChildIndex(root, listProp), 2);
        // a hidden link leaf resolves to -1 (no swing row)
        assertEquals(model.resolveChildIndex(settingsProp, settingsProp.getChildAt(0)), -1);
    }
}
