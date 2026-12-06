/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * Tests of JsonJackNodePaths.displayNameOf: object nodes show their editString display text (e.g. a describedTypes
 * entry its typeName, a map container "map::&lt;size&gt;"), all other nodes their plain name - the same text the
 * tree cells show, so the Attribute Detail dialog and node paths do not diverge from the tree.
 *
 * @author Janusch Rentenatus
 */
public class JsonJackNodePathsNGTest {

    private static final String DESC_JSON = "{\n"
            + "  \"modelName\": \"Mini\",\n"
            + "  \"describedTypes\": {\n"
            + "    \"profile\": { \"typeName\": \"profile\", \"nodeType\": \"OBJECT\" }\n"
            + "  }\n"
            + "}\n";

    private static EditTree importDescription() throws Exception {
        final EditTree tree = JsonTreeConverter.fromJsonString(DESC_JSON, "model");
        for (int i = 0; i < 100; i++) {
            if (tree.getParseQueue().isEmpty() && tree.getPendingNodes().isEmpty()) {
                Thread.sleep(150);
                if (tree.getParseQueue().isEmpty() && tree.getPendingNodes().isEmpty()) {
                    return tree;
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Parser did not settle within the timeout");
    }

    /**
     * displayNameOf: null -> empty, plain property -> its name, describedTypes entry -> "Type profile:OBJECT",
     * map container -> "map::1".
     */
    @Test
    public void testDisplayNameOfUsesEditStringForObjects() throws Exception {
        final EditTree tree = importDescription();
        assertEquals(JsonJackNodePaths.displayNameOf(null), "");

        EditNodeObject mapContainer = null;
        EditNodeObject entry = null;
        for (EditNode c : tree.getRoot().getChildren()) {
            if (c instanceof EditNodeProperty p && "describedTypes".equals(p.getName())) {
                for (EditNode m : p.getChildren()) {
                    if (m instanceof EditNodeObject obj
                            && de.jare.jsoncasted.editor.command.SortNodesCommand.isMapContainer(obj)) {
                        mapContainer = obj;
                        for (EditNode kp : obj.getChildren()) {
                            for (EditNode v : ((EditNodeProperty) kp).getChildren()) {
                                if (v instanceof EditNodeObject e) {
                                    entry = e;
                                }
                            }
                        }
                    }
                }
            }
        }
        assertNotNull(mapContainer);
        assertNotNull(entry);

        assertEquals(JsonJackNodePaths.displayNameOf(mapContainer), "map::1", "map container shows map::<size>");
        assertEquals(JsonJackNodePaths.displayNameOf(entry), "Type profile:OBJECT", "type entry shows Type <typeName>:<nodeType>");

        // the path uses the same display names as the tree cells
        final String path = JsonJackNodePaths.buildNodePath(entry);
        assertTrue(path.contains("Type profile:OBJECT"), "path contains the display text: " + path);
    }
}
