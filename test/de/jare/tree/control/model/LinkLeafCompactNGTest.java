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
              "dangling": { "_woodLink": "this::99" },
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
    public void rendererShowsCompactedLinkOnPropertyRow() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        DefaultMutableTreeNode settings = childByName(root, "settings");
        assertNotNull(settings);

        javax.swing.JTree jtree = new javax.swing.JTree(model);
        de.jare.tree.ui.JsonJackTreeCellRenderer renderer = new de.jare.tree.ui.JsonJackTreeCellRenderer();
        java.awt.Component c = renderer.getTreeCellRendererComponent(
                jtree, settings, false, false, true, 0, false);
        // the link target is rendered on the row (right label) even though the stub has no own row
        StringBuilder texts = new StringBuilder();
        collectLabelTexts(c, texts);
        assertTrue(texts.toString().contains("settings"), texts.toString());
        assertTrue(texts.toString().contains("\u2192 this::1"),
                "compacted link target on the property row: " + texts);
    }

    @Test
    public void propertyRowShowsResolvedTargetTextBeforeArrow() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        // settings -> this::1 resolves tree-locally to the root (has name="root", no @editString
        // -> displayText falls back to the name property)
        DefaultMutableTreeNode settings = childByName(root, "settings");

        javax.swing.JTree jtree = new javax.swing.JTree(model);
        de.jare.tree.ui.JsonJackTreeCellRenderer renderer = new de.jare.tree.ui.JsonJackTreeCellRenderer();
        java.awt.Component c = renderer.getTreeCellRendererComponent(
                jtree, settings, false, false, true, 0, false);
        StringBuilder texts = new StringBuilder();
        collectLabelTexts(c, texts);
        assertTrue(texts.toString().contains("root \u2192 this::1"),
                "resolved target display text before the arrow: " + texts);
    }

    @Test
    public void danglingLinkFallsBackToObjectBeforeArrow() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        DefaultMutableTreeNode dangling = childByName(root, "dangling");

        javax.swing.JTree jtree = new javax.swing.JTree(model);
        de.jare.tree.ui.JsonJackTreeCellRenderer renderer = new de.jare.tree.ui.JsonJackTreeCellRenderer();
        java.awt.Component c = renderer.getTreeCellRendererComponent(
                jtree, dangling, false, false, true, 0, false);
        StringBuilder texts = new StringBuilder();
        collectLabelTexts(c, texts);
        assertTrue(texts.toString().contains("Object \u2192 this::99"),
                "dangling link falls back to the Object stub name: " + texts);
    }

    @Test
    public void arrayStubRowShowsResolvedTargetTextBeforeArrow() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        DefaultMutableTreeNode list = childByName(root, "list");
        DefaultMutableTreeNode linkElement = (DefaultMutableTreeNode) list.getChildAt(0);

        javax.swing.JTree jtree = new javax.swing.JTree(model);
        de.jare.tree.ui.JsonJackTreeCellRenderer renderer = new de.jare.tree.ui.JsonJackTreeCellRenderer();
        java.awt.Component c = renderer.getTreeCellRendererComponent(
                jtree, linkElement, false, false, true, 0, false);
        StringBuilder texts = new StringBuilder();
        collectLabelTexts(c, texts);
        assertTrue(texts.toString().contains("root \u2192 this::1"),
                "array stub row shows the resolved target text too: " + texts);
    }

    @Test
    public void errorStatusWinsOverLinkColor() throws Exception {
        EditTree tree = editTree();
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        DefaultMutableTreeNode settings = childByName(root, "settings");
        EditNode prop = (EditNode) settings.getUserObject();
        prop.setEditStatus(de.jare.jsoncasted.editor.core.EditStatus.ERROR);

        javax.swing.JTree jtree = new javax.swing.JTree(model);
        de.jare.tree.ui.JsonJackTreeCellRenderer renderer = new de.jare.tree.ui.JsonJackTreeCellRenderer();
        java.awt.Component c = renderer.getTreeCellRendererComponent(
                jtree, settings, false, false, true, 0, false);

        java.awt.Color errorColor = de.jare.tree.settings.WoodSettings.INSTANCE.getShownTheme().getColor(
                de.jare.tree.settings.WoodSettings.INSTANCE.getColorPrefix() + "fore.error");
        java.awt.Color linkColor = de.jare.tree.settings.WoodSettings.INSTANCE.getShownTheme().getColor(
                de.jare.tree.settings.WoodSettings.INSTANCE.getColorPrefix() + "fore.link");
        if (errorColor == null || linkColor == null) {
            return; // theme without explicit colors - priority covered by the special==null guard
        }
        javax.swing.JLabel editLabel = firstLabel(c);
        assertNotNull(editLabel);
        assertEquals(editLabel.getForeground(), errorColor,
                "ERROR status is the special color and wins over the link color (last priority)");
        assertNotEquals(editLabel.getForeground(), linkColor);
    }

    private static javax.swing.JLabel firstLabel(java.awt.Component c) {
        if (c instanceof javax.swing.JLabel l) {
            return l;
        }
        if (c instanceof java.awt.Container cont) {
            for (java.awt.Component child : cont.getComponents()) {
                javax.swing.JLabel l = firstLabel(child);
                if (l != null) {
                    return l;
                }
            }
        }
        return null;
    }

    private static void collectLabelTexts(java.awt.Component c, StringBuilder sb) {
        if (c instanceof javax.swing.JLabel l && l.getText() != null) {
            sb.append(l.getText()).append('\n');
        }
        if (c instanceof java.awt.Container cont) {
            for (java.awt.Component child : cont.getComponents()) {
                collectLabelTexts(child, sb);
            }
        }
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
        // swing order follows the visible edit children in order: name, settings, dangling, list
        EditNode danglingProp = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            if ("dangling".equals(root.getChildAt(i).getName())) {
                danglingProp = root.getChildAt(i);
            }
        }
        EditNode[] inOrder = {nameProp, settingsProp, danglingProp, listProp};
        for (int i = 0; i < inOrder.length; i++) {
            assertEquals(model.resolveChildIndex(root, inOrder[i]), i, "swing index of " + inOrder[i].getName());
        }
        // a hidden link leaf resolves to -1 (no swing row)
        assertEquals(model.resolveChildIndex(settingsProp, settingsProp.getChildAt(0)), -1);
    }

    private static final String JSON_LINKS = """
            {
              "_woodObjectId": 1,
              "target": { "_woodObjectId": 7, "x": 1 },
              "ref": { "_woodLink": "this::7" },
              "comments": <"2">[ "a", "b" ],
              "arrLink": <"this::2">,
              "one": [ { "_woodLink": "this::1" } ],
              "list": [ { "_woodLink": "this::1" }, 5 ]
            }
            """;

    private static String rowTexts(JackTreeModel model, DefaultMutableTreeNode row) {
        javax.swing.JTree jtree = new javax.swing.JTree(model);
        de.jare.tree.ui.JsonJackTreeCellRenderer renderer = new de.jare.tree.ui.JsonJackTreeCellRenderer();
        java.awt.Component c = renderer.getTreeCellRendererComponent(
                jtree, row, false, false, true, 0, false);
        StringBuilder texts = new StringBuilder();
        collectLabelTexts(c, texts);
        return texts.toString();
    }

    @Test
    public void objectTargetWithoutNameShowsObjectNotWoodId() throws Exception {
        EditTree tree = JsonTreeConverter.fromJsonString(JSON_LINKS, "test");
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();

        DefaultMutableTreeNode ref = childByName(root, "ref");
        assertNotNull(ref);
        String texts = rowTexts(model, ref);
        // the target (this::7) has a woodId but no name property and no @editString: the row must show
        // the stub name "Object" like the target's own row in the resource tree - NOT the woodId "7"
        assertTrue(texts.contains("Object \u2192 this::7"),
                "object target without name falls back to the stub name, not the woodId: " + texts);
    }

    @Test
    public void wholeArrayDiamondLinkShowsArrayBeforeArrow() throws Exception {
        EditTree tree = JsonTreeConverter.fromJsonString(JSON_LINKS, "test");
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();

        DefaultMutableTreeNode arrLink = childByName(root, "arrLink");
        assertNotNull(arrLink);
        assertEquals(arrLink.getChildCount(), 0, "the array link stub has no own swing row");
        String texts = rowTexts(model, arrLink);
        // the target (this::2) is the array property "comments" -> short form "= Array -> syn::id"
        assertTrue(texts.contains("Array \u2192 this::2"),
                "whole-array link renders as Array before the arrow: " + texts);
    }

    @Test
    public void mintedDisplayIsFallbackLabelWithoutTemplate() throws Exception {
        // a stash snapshot is model-less: an object row without an @editString template shows the
        // minted display text instead of the bare "Object"
        EditTree tree = JsonTreeConverter.fromJsonString("{\"obj\": {\"a\": 1}}", "test");
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        DefaultMutableTreeNode objProp = childByName(root, "obj");
        assertNotNull(objProp);
        DefaultMutableTreeNode objRow = (DefaultMutableTreeNode) objProp.getChildAt(0);
        EditNodeObject obj = (EditNodeObject) objRow.getUserObject();
        obj.setMintedDisplay("map[3]");

        String texts = rowTexts(model, objRow);
        assertTrue(texts.contains("map[3]"),
                "minted display text is the label when no template resolves: " + texts);
    }

    @Test
    public void singleLinkElementInArrayKeepsItsRow() throws Exception {
        EditTree tree = JsonTreeConverter.fromJsonString(JSON_LINKS, "test");
        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();

        // "one": [ { "_woodLink": ... } ] - the JSON value is an ARRAY, so the property type stays
        // ARRAY even with a single linked element: the item keeps its own row (structural distinction,
        // no childCount heuristic). In contrast "arrLink": <"this::2"> has a stub OBJECT as its JSON
        // value -> property type OBJECT -> compacted (see wholeArrayDiamondLinkShowsArrayBeforeArrow).
        DefaultMutableTreeNode one = childByName(root, "one");
        assertNotNull(one);
        EditNodeProperty oneProp = (EditNodeProperty) one.getUserObject();
        assertEquals(oneProp.getType(), de.jare.jsoncasted.lang.JsonNodeType.ARRAY);
        assertFalse(JackTreeModel.isHiddenLinkLeaf(oneProp, oneProp.getChildAt(0)),
                "a single linked element of an array keeps its row");
        assertEquals(one.getChildCount(), 1);

        // a multi-element array keeps every item row, link items included
        DefaultMutableTreeNode list = childByName(root, "list");
        assertNotNull(list);
        EditNodeProperty listProp = (EditNodeProperty) list.getUserObject();
        assertFalse(JackTreeModel.isHiddenLinkLeaf(listProp, listProp.getChildAt(0)),
                "link items inside a multi-element array keep their rows");
        assertEquals(list.getChildCount(), 2);
    }
}
