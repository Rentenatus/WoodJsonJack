/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditBundle;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * Tests for the rename dialog's headless logic ({@link BundleRenameDialog#renameableItems} and
 * {@link BundleRenameDialog#validate}): the main item is not renamable, blank/taken/unknown names
 * are rejected with a message.
 *
 * <p>Note: the temp dir prefix must not contain "bundle" (namespaced parse mode).</p>
 *
 * @author Janusch Rentenatus
 */
public class BundleRenameDialogNGTest {

    private static Path tempDir;

    @BeforeClass
    public static void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("zzz");
    }

    @AfterClass
    public static void removeTempDir() throws IOException {
        if (tempDir != null) {
            try (var walk = Files.walk(tempDir)) {
                for (Path child : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    private static String write(String name, String content) throws IOException {
        final Path file = tempDir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file.toFile().getCanonicalPath().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String provider(String synonym, String path) {
        return "{\"synonym\": \"" + synonym + "\", \"filename\": \"" + path + "\"}";
    }

    private static String box(String... lines) {
        return "\"_woodProviders\": [" + String.join(", ", lines) + "]";
    }

    private static EditBundle openFixture() throws Exception {
        final String b = write("B.json", "{\"shared\": {\"_woodObjectId\": \"5\"}}");
        final String a = write("A.json", "{" + box(provider("dep", b))
                + ", \"ref\": {\"_woodLink\": \"dep::5\"}}");
        final String e = write("E.json", "{" + box(provider("dep", b))
                + ", \"ref\": {\"_woodLink\": \"dep::5\"}}");
        write("P.json", "{" + box(provider("subA", a), provider("subE", e)) + ", \"anything\": 1}");
        return EditBundle.open(tempDir.resolve("P.json").toFile().getCanonicalFile());
    }

    @Test
    public void renameableItemsListsProvidersWithoutMain() throws Exception {
        final EditBundle bundle = openFixture();
        try {
            final List<String> items = BundleRenameDialog.renameableItems(bundle);
            assertTrue(items.contains("subA") && items.contains("subE") && items.contains("dep"),
                    items.toString());
            assertFalse(items.contains("self"), "main item not renamable: " + items);
            assertFalse(items.contains("this"), "main item not renamable: " + items);
        } finally {
            bundle.close();
        }
    }

    @Test
    public void validateRejectsBlankTakenAndUnknown() throws Exception {
        final EditBundle bundle = openFixture();
        try {
            assertNull(BundleRenameDialog.validate(bundle, "dep", "dep2"), "valid rename");
            assertNotNull(BundleRenameDialog.validate(bundle, "dep", "  "), "blank rejected");
            assertNotNull(BundleRenameDialog.validate(bundle, "dep", "subA"), "taken rejected");
            assertNotNull(BundleRenameDialog.validate(bundle, "nope", "x"), "unknown rejected");
            assertNotNull(BundleRenameDialog.validate(bundle, null, "x"), "no selection rejected");
        } finally {
            bundle.close();
        }
    }
}
