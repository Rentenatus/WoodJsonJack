/* <copyright>
 * Copyright (C) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.control.model;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.lang.JsonTerms;
import de.jare.jsoncasted.model.JsonCollectionType;
import de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor;
import de.jare.jsoncasted.model.item.JsonAnnotation;
import javax.swing.tree.DefaultMutableTreeNode;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * {@code @woodHidden} field hiding (annotations concept): a field whose descriptor declares the
 * annotation gets no own row in the swing tree (JackTreeModel skips it like a hidden link leaf), but the
 * EditTree keeps the field - parse and save are untouched, the value stays in the JSON.
 *
 * @author Janusch Rentenatus
 */
public class WoodHiddenNGTest {

    private static final String JSON = """
            {
              "_woodObjectId": 1,
              "name": "root",
              "visible": "yes"
            }
            """;

    private static EditNodeProperty property(EditNode root, String name) {
        for (int i = 0; i < root.getChildCount(); i++) {
            EditNode c = root.getChildAt(i);
            if (c instanceof EditNodeProperty p && name.equals(p.getName())) {
                return p;
            }
        }
        return null;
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

    /**
     * A field with @woodHidden on its descriptor is hidden in the swing tree but stays in the EditTree.
     */
    @Test
    public void woodHiddenFieldHasNoSwingRowButStaysInEditTree() throws Exception {
        EditTree tree = JsonTreeConverter.fromJsonString(JSON, "test");
        EditNode root = tree.getRoot();
        EditNodeProperty nameProp = property(root, "name");
        EditNodeProperty visibleProp = property(root, "visible");
        assertNotNull(nameProp, "field 'name' parsed");
        assertNotNull(visibleProp, "field 'visible' parsed");

        JsonFieldDescriptor hidden = new JsonFieldDescriptor("name", "String", JsonCollectionType.NONE, false, false, null, null);
        hidden.addAnnotation(JsonAnnotation.woodHidden());
        nameProp.setJsonField(hidden);
        visibleProp.setJsonField(new JsonFieldDescriptor("visible", "String", JsonCollectionType.NONE, false, false, null, null));

        assertTrue(JackTreeModel.isHiddenLinkLeaf(root, nameProp), "@woodHidden field is hidden");
        assertFalse(JackTreeModel.isHiddenLinkLeaf(root, visibleProp), "plain field stays visible");
        assertEquals(hidden.getAnnotation(JsonTerms.TERM_ANNOTATION_WOOD_HIDDEN).getName(),
                JsonTerms.TERM_ANNOTATION_WOOD_HIDDEN);

        JackTreeModel model = new JackTreeModel(tree);
        DefaultMutableTreeNode rootSwing = (DefaultMutableTreeNode) model.getRoot();
        assertNull(childByName(rootSwing, "name"), "hidden field has no swing row");
        assertNotNull(childByName(rootSwing, "visible"), "visible field keeps its row");

        // the EditTree itself is untouched - both fields are still there, so parse/save keep the value
        assertEquals(root.getChildCount(), 2, "EditTree still carries the hidden field");
        assertNotNull(property(root, "name"));
    }
}
