/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.tree.control.JackMasterControl;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import org.testng.annotations.Test;

/**
 * Regression tests of the open-tab guard (concept CONCEPT_ProjectImports.md): a double-click on an
 * already open file must select the existing tab, never open a second isolated copy. The pure lookup
 * {@link WoodWindow#findByFile(Map, File)} decides - canonical path identity, one file is one file
 * regardless of spelling or dot segments.
 *
 * @author Janusch Rentenatus
 */
public class OpenTabGuardNGTest {

    /**
     * The same file under a different spelling (dot segment, relative vs absolute) is the same tab.
     */
    @Test
    public void testSameFileDifferentSpellingFindsTheTab() throws IOException {
        final Path dir = Files.createTempDirectory("wjj-opentab");
        final File real = dir.resolve("config.json").toFile();
        Files.writeString(real.toPath(), "{}");
        final File dotted = new File(dir.toFile(), "./config.json");

        final Map<JackEditTreeContainer, File> editorFiles = new HashMap<>();
        final JackEditTreeContainer container = new JackEditTreeContainer(new JackMasterControl(), "this", "this");
        editorFiles.put(container, real);

        assertSame(WoodWindow.findByFile(editorFiles, dotted), container,
                "the dotted spelling finds the open tab");
        assertSame(WoodWindow.findByFile(editorFiles, real), container);
    }

    /**
     * A file that is not open is not found; a null file never matches.
     */
    @Test
    public void testUnknownOrNullFileIsNotFound() {
        final Map<JackEditTreeContainer, File> editorFiles = new HashMap<>();
        editorFiles.put(new JackEditTreeContainer(new JackMasterControl(), "this", "this"),
                new File("somewhere/config.json"));

        assertNull(WoodWindow.findByFile(editorFiles, new File("elsewhere/other.json")));
        assertNull(WoodWindow.findByFile(editorFiles, null), "null never matches");
        assertNull(WoodWindow.findByFile(new HashMap<>(), new File("somewhere/config.json")),
                "no tabs open - nothing to select");
    }
}
