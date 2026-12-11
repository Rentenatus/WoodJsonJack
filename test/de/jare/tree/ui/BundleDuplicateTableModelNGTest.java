/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.BundleDuplicator;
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
 * Tests for {@link BundleDuplicateTableModel} (the bundle duplicate dialog's model): rows from the
 * plan, main row locked (always copied, checkbox not editable), name/path editable and handed back
 * in {@code toEntries()}, copy checkbox toggleable for sub resources, and validate() catching blank
 * and duplicate new names.
 *
 * <p>Note: the temp dir prefix must not contain "bundle" (namespaced parse mode, see
 * BundleDuplicatorNGTest in jsonCasted_edit).</p>
 *
 * @author Janusch Rentenatus
 */
public class BundleDuplicateTableModelNGTest {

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

    private static String write(Path dir, String name, String content) throws IOException {
        final Path file = dir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file.toFile().getCanonicalPath().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String provider(String synonym, String path) {
        return "{\"synonym\": \"" + synonym + "\", \"filename\": \"" + path + "\"}";
    }

    private static String box(String... lines) {
        return "\"_woodProviders\": [" + String.join(", ", lines) + "]";
    }

    private static Path writeBundle(Path dir) throws IOException {
        final String b = write(dir, "B.json", "{\"shared\": {\"_woodObjectId\": \"5\"}}");
        final String a = write(dir, "A.json", "{" + box(provider("dep", b))
                + ", \"ref\": {\"_woodLink\": \"dep::5\"}}");
        write(dir, "P.json", "{" + box(provider("subA", a)) + ", \"anything\": 1}");
        return dir.resolve("P.json").toFile().getCanonicalFile().toPath();
    }

    @Test
    public void modelMirrorsPlanAndMainRowIsLocked() throws Exception {
        final Path dir = Files.createTempDirectory(tempDir, "model");
        final EditBundle bundle = EditBundle.open(writeBundle(dir).toFile());
        try {
            final List<BundleDuplicator.Entry> plan = BundleDuplicator.plan(bundle);
            final BundleDuplicateTableModel model = BundleDuplicateTableModel.fromPlan(plan);
            assertEquals(model.getRowCount(), plan.size());
            assertEquals(model.getColumnCount(), 4);

            // main row: first, copy locked
            assertTrue(model.getValueAt(0, BundleDuplicateTableModel.COL_COPY).equals(Boolean.TRUE));
            assertFalse(model.isCellEditable(0, BundleDuplicateTableModel.COL_COPY),
                    "main copy checkbox is locked");
            model.setValueAt(Boolean.FALSE, 0, BundleDuplicateTableModel.COL_COPY);
            assertEquals(model.getValueAt(0, BundleDuplicateTableModel.COL_COPY), Boolean.TRUE,
                    "main stays copied");
            assertFalse(model.isCellEditable(0, BundleDuplicateTableModel.COL_RESOURCE),
                    "old name is read-only");

            // sub row: checkbox editable, name/path editable and handed back
            assertTrue(model.isCellEditable(1, BundleDuplicateTableModel.COL_COPY));
            assertTrue(model.isCellEditable(1, BundleDuplicateTableModel.COL_NEW_NAME));
            assertTrue(model.isCellEditable(1, BundleDuplicateTableModel.COL_NEW_PATH));
            model.setValueAt(Boolean.FALSE, 1, BundleDuplicateTableModel.COL_COPY);
            model.setValueAt("dep2", 1, BundleDuplicateTableModel.COL_NEW_NAME);
            model.setValueAt("/tmp/x/dep2.json", 1, BundleDuplicateTableModel.COL_NEW_PATH);

            final List<BundleDuplicator.Entry> entries = model.toEntries();
            assertEquals(entries.size(), plan.size());
            assertFalse(entries.get(1).copy(), "copy toggle handed back");
            assertEquals(entries.get(1).newName(), "dep2");
            assertEquals(entries.get(1).newPath(), "/tmp/x/dep2.json");
            assertEquals(entries.get(1).sourcePath(), plan.get(1).sourcePath(), "source path kept");
            assertTrue(entries.get(0).main() && entries.get(0).copy());
            assertNull(model.validate(), "valid after edits");
        } finally {
            bundle.close();
        }
    }

    @Test
    public void validateCatchesBlankAndDuplicateNames() throws Exception {
        final Path dir = Files.createTempDirectory(tempDir, "valid");
        final EditBundle bundle = EditBundle.open(writeBundle(dir).toFile());
        try {
            final BundleDuplicateTableModel model =
                    BundleDuplicateTableModel.fromPlan(BundleDuplicator.plan(bundle));
            model.setValueAt("  ", 1, BundleDuplicateTableModel.COL_NEW_NAME);
            assertNotNull(model.validate(), "blank name rejected");
            model.setValueAt("subA2", 1, BundleDuplicateTableModel.COL_NEW_NAME);
            model.setValueAt("subA2", 2, BundleDuplicateTableModel.COL_NEW_NAME);
            assertNotNull(model.validate(), "duplicate new name rejected");
        } finally {
            bundle.close();
        }
    }
}
