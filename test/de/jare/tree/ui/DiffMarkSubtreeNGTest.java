/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import java.util.HashMap;
import java.util.Map;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;

/**
 * ADD/REMOVE marks cover the whole subtree: when an object is added or removed, all its children and
 * grandchildren carry the same mark as the ancestor (DiffMarkBuilder.putSubtree).
 *
 * @author Janusch Rentenatus
 */
public class DiffMarkSubtreeNGTest {

    private static EditTree tree(String json) throws Exception {
        return JsonTreeConverter.fromJsonString(json, "t");
    }

    private static EditNodeAbstract child(EditNodeAbstract parent, String name) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            EditNode c = parent.getChildAt(i);
            if (c instanceof EditNodeAbstract a && name.equals(a.getName())) {
                return a;
            }
        }
        return null;
    }

    @Test
    public void addedObjectMarksWholeSubtree() throws Exception {
        final EditTree ours = tree("{\"a\": 1}");
        final String theirsJson = "{\"a\": 1, \"added\": {\"x\": 1, \"sub\": {\"y\": 2}}}";
        final EditTree theirs = tree(theirsJson);
        final EditTree copy = tree(theirsJson);

        final Map<EditNodeAbstract, DiffMark> marksLeft = new HashMap<>();
        final Map<EditNodeAbstract, DiffMark> marksRight = new HashMap<>();
        DiffMarkBuilder.build(DiffViewController.Kind.W2, ours, theirs.getRoot(), copy,
                marksLeft, marksRight, new HashMap<>(), new HashMap<>());

        // the added object lives in the right pane (the copy): 'added' -> object -> x, sub -> y
        EditNodeAbstract addedProp = child(copy.getRoot(), "added");
        assertNotNull(addedProp);
        EditNodeAbstract addedObj = addedProp.getChildAt(0) instanceof EditNodeAbstract o ? o : null;
        assertNotNull(addedObj);
        EditNodeAbstract x = child(addedObj, "x");
        EditNodeAbstract subProp = child(addedObj, "sub");
        EditNodeAbstract subObj = subProp != null && subProp.getChildCount() > 0
                ? (EditNodeAbstract) subProp.getChildAt(0) : null;
        EditNodeAbstract y = subObj != null ? child(subObj, "y") : null;

        for (EditNodeAbstract n : new EditNodeAbstract[]{addedObj, x, subProp, subObj, y}) {
            assertNotNull(n);
            DiffMark m = marksRight.get(n);
            assertNotNull(m, "subtree node marked: " + n.getName());
            assertEquals(m.getType(), DiffMark.MarkType.ADD, "ADD radiates into the subtree: " + n.getName());
        }
        assertTrue(marksLeft.isEmpty(), "nothing added on the left pane");
    }

    @Test
    public void removedObjectMarksWholeSubtree() throws Exception {
        final String oursJson = "{\"a\": 1, \"gone\": {\"x\": 1, \"sub\": {\"y\": 2}}}";
        final EditTree ours = tree(oursJson);
        final EditTree theirs = tree("{\"a\": 1}");
        final EditTree copy = tree("{\"a\": 1}");

        final Map<EditNodeAbstract, DiffMark> marksLeft = new HashMap<>();
        final Map<EditNodeAbstract, DiffMark> marksRight = new HashMap<>();
        DiffMarkBuilder.build(DiffViewController.Kind.W2, ours, theirs.getRoot(), copy,
                marksLeft, marksRight, new HashMap<>(), new HashMap<>());

        EditNodeAbstract goneProp = child(ours.getRoot(), "gone");
        assertNotNull(goneProp);
        EditNodeAbstract goneObj = (EditNodeAbstract) goneProp.getChildAt(0);
        EditNodeAbstract x = child(goneObj, "x");
        EditNodeAbstract subProp = child(goneObj, "sub");
        EditNodeAbstract subObj = (EditNodeAbstract) subProp.getChildAt(0);
        EditNodeAbstract y = child(subObj, "y");

        for (EditNodeAbstract n : new EditNodeAbstract[]{goneObj, x, subProp, subObj, y}) {
            assertNotNull(n);
            DiffMark m = marksLeft.get(n);
            assertNotNull(m, "subtree node marked: " + n.getName());
            assertEquals(m.getType(), DiffMark.MarkType.REMOVE, "REMOVE radiates into the subtree: " + n.getName());
        }
    }
}
