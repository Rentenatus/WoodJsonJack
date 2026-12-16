/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.lang.JsonNodeType;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * F6 (dependent-models.md §11): the model view marks described type entries whose {@code origin} is EXTERNAL or
 * DEEP_EXTERNAL (imported clones) in the link color - detected by {@link JsonJackTreeCellRenderer#hasExternalOrigin}.
 *
 * @author Janusch Rentenatus
 */
public class F6OriginRenderNGTest {

    private static EditNodeObject typeEntry(String originValue) throws Exception {
        final EditNodeObject obj = new EditNodeObject("Tarif");
        if (originValue != null) {
            final EditNodeProperty origin = new EditNodeProperty("origin", JsonNodeType.STRING);
            origin.setValue(originValue);
            // addChild is package-private in jce - attach via reflection for this pure structure probe
            final java.lang.reflect.Method addChild = de.jare.jsoncasted.editor.core.EditNodeAbstract.class
                    .getDeclaredMethod("addChild", de.jare.jsoncasted.editor.core.EditNodeAbstract.class,
                            de.jare.jsoncasted.editor.core.EditTimes.class);
            addChild.setAccessible(true);
            addChild.invoke(obj, origin, new de.jare.jsoncasted.editor.core.EditTimes());
        }
        return obj;
    }

    @Test
    public void testExternalOriginIsDetected() throws Exception {
        assertTrue(JsonJackTreeCellRenderer.hasExternalOrigin(typeEntry("EXTERNAL")));
        assertTrue(JsonJackTreeCellRenderer.hasExternalOrigin(typeEntry("DEEP_EXTERNAL")));
        assertTrue(JsonJackTreeCellRenderer.hasExternalOrigin(typeEntry("external")), "literal is matched case-insensitive");
    }

    @Test
    public void testOwnOrMissingOriginIsNotExternal() throws Exception {
        assertFalse(JsonJackTreeCellRenderer.hasExternalOrigin(typeEntry("OWN")));
        assertFalse(JsonJackTreeCellRenderer.hasExternalOrigin(typeEntry(null)), "own type entry has no origin field");
    }
}
