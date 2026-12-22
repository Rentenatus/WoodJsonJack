/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.model.JackTreeModel;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import org.testng.annotations.Test;

import static org.testng.Assert.*;

/**
 * Tests for the Object pane's model sync hook: selecting a field row in the bottom Object pane
 * reports the row's field property to the hook (WoodWindow wires it to the active container's
 * ModelViewController.syncFromObjectPane, so the field declaration is selected in the right model
 * pane). The jsonType header row and synthetic rows carry no property and stay silent.
 *
 * @author Janusch Rentenatus
 */
public class JsonJackObjectPaneSyncHookNGTest {

    private static final String JSON = "{\"target\": {\"name\": \"Target\"}, \"a\": 1, \"count\": 5}";

    private static EditTree importTree() throws Exception {
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(JSON, JsonDebugLevel.SIMPLE), "root");
    }

    /**
     * Minimal focus component: the table model only reads the tree model from it.
     */
    private static TreeFocusComponent componentOf(EditTree tree) {
        final JackTreeModel treeModel = new JackTreeModel(tree);
        return new TreeFocusComponent() {
            @Override
            public JTree getTree() {
                return null;
            }

            @Override
            public JackTreeModel getModel() {
                return treeModel;
            }

            @Override
            public JackMasterControl getJackMaster() {
                return null;
            }
        };
    }

    private static EditNodeProperty childProperty(EditTree tree, String name) {
        for (int i = 0; i < tree.getRoot().getChildCount(); i++) {
            final EditNodeAbstract child = tree.getRoot().getChildAt(i);
            if (child instanceof EditNodeProperty prop && name.equals(prop.getName())) {
                return prop;
            }
        }
        return null;
    }

    /**
     * A row selection reports the row's field property to the hook; the header row (row 0) fires nothing.
     */
    @Test
    public void rowSelectionReportsFieldPropertyToHook() throws Exception {
        final EditTree tree = importTree();
        final JsonJackObjectPane pane = new JsonJackObjectPane(new JackMasterControl(), null);
        final JsonJackObjectTableModel model = (JsonJackObjectTableModel) pane.getTable().getModel();
        model.onEditorSelected(componentOf(tree), null);
        model.onNodeSelected(new DefaultMutableTreeNode(tree.getRoot()), null, false);

        final AtomicReference<EditNodeProperty> captured = new AtomicReference<>();
        pane.setModelSyncHook(captured::set);

        final int rowCount = model.getRowCount();
        assertTrue(rowCount >= 2, "header plus at least one field row");

        pane.getTable().getSelectionModel().setSelectionInterval(0, 0);
        assertNull(captured.get(), "the jsonType header row carries no field property");

        int countRow = -1;
        for (int r = 1; r < rowCount; r++) {
            if ("count".equals(String.valueOf(model.getValueAt(r, 0)))) {
                countRow = r;
                break;
            }
        }
        assertTrue(countRow > 0, "row of field 'count' found");
        pane.getTable().getSelectionModel().setSelectionInterval(countRow, countRow);
        assertSame(captured.get(), childProperty(tree, "count"),
                "the clicked row reports its own field property to the hook");
    }

    /**
     * Without a hook set, a row selection must not fail - the pane works standalone as before.
     */
    @Test
    public void rowSelectionWithoutHookDoesNotFail() throws Exception {
        final EditTree tree = importTree();
        final JsonJackObjectPane pane = new JsonJackObjectPane(new JackMasterControl(), null);
        final JsonJackObjectTableModel model = (JsonJackObjectTableModel) pane.getTable().getModel();
        model.onEditorSelected(componentOf(tree), null);
        model.onNodeSelected(new DefaultMutableTreeNode(tree.getRoot()), null, false);

        assertTrue(model.getRowCount() >= 2);
        pane.getTable().getSelectionModel().setSelectionInterval(1, 1);
        assertEquals(pane.getTable().getSelectedRow(), 1);
    }
}
