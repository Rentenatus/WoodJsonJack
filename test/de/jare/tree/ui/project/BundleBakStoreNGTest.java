/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.ProjectFileService;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Regression tests of the bundle BAK store (concept docs/concepts/CONCEPT_ProjectImports.md,
 * section 10): a snapshot is a self-contained deep copy of the bundle below
 * {@code .wood/bak/<bundle>/<contentHash>/}, the stand name IS the content hash - an unchanged
 * bundle reuses its stand, a changed bundle gets a new one; pruning keeps the newest stands.
 *
 * @author Janusch Rentenatus
 */
public class BundleBakStoreNGTest {

    private static final ProjectFileService SERVICE = new ProjectFileService();

    private Path tempRoot;
    private File projectRoot;
    private File bundle;

    @BeforeMethod
    public void setUp() throws IOException {
        tempRoot = Files.createTempDirectory("wjj-bakstore");
        projectRoot = tempRoot.resolve("myproject").toFile();
        write("myproject/.wood/project.json", "{\n  \"name\": \"myproject\",\n  \"roots\": [\n"
                + "    { \"name\": \"json\", \"type\": \"json\", \"path\": \"./json\" }\n"
                + "  ]\n}\n");
        bundle = tempRoot.resolve("myproject/json/app").toFile();
        write("myproject/json/app/app.json", "{\"_woodObjectId\": \"1\", \"value\": \"A\"}");
        write("myproject/json/app/sub.json", "{\"note\": {\"_woodObjectId\": \"2\"}}");
        final BundleDescriptor descriptor = new BundleDescriptor("app", "app.json");
        descriptor.getFiles().add("sub.json");
        try {
            SERVICE.saveBundleDescriptor(bundle, descriptor);
        } catch (Exception e) {
            throw new IOException("fixture failed: " + e.getMessage(), e);
        }
    }

    @AfterMethod
    public void tearDown() throws IOException {
        if (tempRoot != null) {
            try (var walk = Files.walk(tempRoot)) {
                for (Path child : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    /**
     * A snapshot is a self-contained deep copy: descriptor and all files travel into
     * {@code .wood/bak/app/<hash>/}, the stand name is the content hash of the bundle folder.
     */
    @Test
    public void testSnapshotFreezesTheWholeBundleUnderTheContentHash() throws Exception {
        final File stand = BundleBakStore.snapshot(projectRoot, bundle);

        assertEquals(stand.getParentFile().getName(), "app");
        assertEquals(stand.getParentFile().getParentFile().getName(), "bak");
        assertEquals(stand.getName(), BundleBakStore.contentHash(bundle),
                "the stand name IS the content hash");
        assertTrue(new File(stand, ".woodbundle.json").isFile(), "the descriptor travels with the stand");
        assertTrue(new File(stand, "app.json").isFile(), "the main travels");
        assertTrue(new File(stand, "sub.json").isFile(), "the sub file travels - self-contained");
        assertEquals(SERVICE.loadBundleDescriptor(stand).getName(), "app",
                "the stand is a readable bundle copy");
    }

    /**
     * Dedupe for free: an unchanged bundle re-snapshots to the SAME stand (only the timestamp
     * refreshes) - no stand growth without content change.
     */
    @Test
    public void testUnchangedBundleReusesTheSameStand() throws Exception {
        final File first = BundleBakStore.snapshot(projectRoot, bundle);
        final File second = BundleBakStore.snapshot(projectRoot, bundle);

        assertEquals(second, first, "same content - same stand");
        assertEquals(BundleBakStore.stands(projectRoot, "app").size(), 1, "no second stand");
    }

    /**
     * A changed bundle gets a new stand; stands are listed newest first; pruning keeps the newest.
     */
    @Test
    public void testChangedBundleGetsNewStandAndPruneKeepsNewest() throws Exception {
        final File first = BundleBakStore.snapshot(projectRoot, bundle);
        // make the second stand visibly newer even on coarse filesystems
        first.setLastModified(first.lastModified() - 60_000);
        write("myproject/json/app/app.json", "{\"_woodObjectId\": \"1\", \"value\": \"B\"}");
        final File second = BundleBakStore.snapshot(projectRoot, bundle);

        assertNotEquals(second.getName(), first.getName(), "changed content - new hash - new stand");
        final List<BundleBakStore.BakStand> stands = BundleBakStore.stands(projectRoot, "app");
        assertEquals(stands.size(), 2);
        assertEquals(stands.get(0).getFolder(), second, "newest first");

        final int deleted = BundleBakStore.prune(projectRoot, "app", 1);
        assertEquals(deleted, 1);
        final List<BundleBakStore.BakStand> remaining = BundleBakStore.stands(projectRoot, "app");
        assertEquals(remaining.size(), 1);
        assertEquals(remaining.get(0).getFolder(), second, "the newest stand survives the prune");
    }

    /**
     * The hash is content-sensitive and spelling-stable: one byte changes it, the walk order
     * does not (sorted); bundle names with dots map to nested folders like the import cache.
     */
    @Test
    public void testContentHashSensitivityAndDottedNamePath() throws Exception {
        final String hashA = BundleBakStore.contentHash(bundle);
        write("myproject/json/app/sub.json", "{\"note\": {\"_woodObjectId\": \"2\", \"x\": 1}}");
        final String hashB = BundleBakStore.contentHash(bundle);
        assertNotEquals(hashB, hashA, "one changed byte changes the hash");

        assertEquals(BundleBakStore.bakRoot(projectRoot, "base.logging").getPath()
                .replace('\\', '/'),
                new File(projectRoot, ".wood/bak/base/logging").getPath().replace('\\', '/'),
                "dots in bundle names become separators, like the import cache");
    }

    private void write(String relative, String content) throws IOException {
        final Path file = tempRoot.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }
}
