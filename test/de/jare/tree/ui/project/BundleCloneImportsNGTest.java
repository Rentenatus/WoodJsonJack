/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.jsoncasted.lang.JsonNode;
import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.BundleImport;
import de.jare.jsoncasted.project.ProjectFileService;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Regression tests of the import integration of the clone and the rename maintenance (concept
 * docs/concepts/CONCEPT_ProjectImports.md, section 6, PLAN_ProjectImports.md phase 4): a shallow
 * clone converts bundle-owned external provider references into {@code imports} entries of the
 * clone descriptor (bundle name as the link identity, {@code item} for non-main resources) and
 * rewrites the {@code _woodLink} synonyms - loose external files stay file-relative; the deep
 * mode is untouched; the project-wide rename rewrites the importers' {@code bundle} fields.
 *
 * @author Janusch Rentenatus
 */
public class BundleCloneImportsNGTest {

    private static final ProjectFileService SERVICE = new ProjectFileService();

    private Path tempRoot;
    private File projectRoot;

    @BeforeMethod
    public void setUp() throws IOException {
        tempRoot = Files.createTempDirectory("wjj-clone-imports");
        projectRoot = tempRoot.resolve("myproject").toFile();
        write("myproject/.wood/project.json", "{\n  \"name\": \"myproject\",\n  \"roots\": [\n"
                + "    { \"name\": \"json\", \"type\": \"json\", \"path\": \"./json\" }\n"
                + "  ]\n}\n");
        // the foreign bundle "base" with a main and a non-main file
        write("myproject/json/base/base.json", "{\"shared\": {\"_woodObjectId\": \"7\", \"text\": \"B\"}}");
        write("myproject/json/base/extra.json", "{\"note\": {\"_woodObjectId\": \"8\"}}");
        writeBundleDescriptor("myproject/json/base", "base", "base.json", "extra.json");
        // a loose external file without any bundle
        write("myproject/loose/loose.json", "{\"_woodObjectId\": \"1\"}");
        // the bundle to clone: providers into base (main + non-main) and one loose reference
        write("myproject/json/app/app.json",
                "{\"_woodProviders\": ["
                        + "{\"synonym\": \"ext\", \"filename\": \"../base/base.json\"},"
                        + "{\"synonym\": \"ext2\", \"filename\": \"../base/extra.json\"},"
                        + "{\"synonym\": \"loose\", \"filename\": \"../../loose/loose.json\"}],"
                        + "\"a\": {\"_woodLink\": \"ext::7\"},"
                        + "\"b\": {\"_woodLink\": \"ext2::8\"},"
                        + "\"c\": {\"_woodLink\": \"loose::1\"}}");
        writeBundleDescriptor("myproject/json/app", "app", "app.json");
    }

    @AfterMethod
    public void tearDown() throws IOException {
        if (tempRoot != null) {
            try (var walk = Files.walk(tempRoot)) {
                for (Path child : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    /**
     * Shallow clone: the two bundle-owned external providers become imports entries (main without
     * item, non-main with item), their provider entries leave the copied file, and the links are
     * rewritten to the import synonyms. The loose external file stays file-relative.
     */
    @Test
    public void testShallowCloneConvertsBundleOwnedExternalsToImports() throws Exception {
        final File clone = BundleCloner.clone(new File(projectRoot, "json/app"), false);
        assertEquals(clone.getName(), "app_copy");

        final BundleDescriptor cloneDescriptor = SERVICE.loadBundleDescriptor(clone);
        assertEquals(cloneDescriptor.getImports().size(), 2, "main import + item import");
        assertImport(cloneDescriptor, "base", null);
        assertImport(cloneDescriptor, "base", "extra.json");

        final Map<String, String> providers = providersOf(new File(clone, "app.json"));
        assertFalse(providers.containsKey("ext"), "the main provider entry is gone: " + providers);
        assertFalse(providers.containsKey("ext2"), "the item provider entry is gone: " + providers);
        assertEquals(providers.get("loose"), "../../loose/loose.json",
                "the loose file stays file-relative");

        final List<String> links = woodLinksOf(new File(clone, "app.json"));
        assertTrue(links.contains("base::7"), "the main link rewired to the bundle name: " + links);
        assertTrue(links.contains("extra::8"), "the item link rewired to the item base name: " + links);
        assertTrue(links.contains("loose::1"), "the loose link untouched: " + links);
    }

    /**
     * Deep clone is untouched by the import conversion: external files relocate into the clone,
     * no imports entry is written.
     */
    @Test
    public void testDeepCloneStaysDeepAndWritesNoImports() throws Exception {
        final File clone = BundleCloner.clone(new File(projectRoot, "json/app"), true);

        final BundleDescriptor cloneDescriptor = SERVICE.loadBundleDescriptor(clone);
        assertTrue(cloneDescriptor.getImports().isEmpty(), "deep mode relocates, it does not import");
        assertTrue(new File(clone, "base.json").isFile(), "the external main relocated into the clone");
        assertTrue(new File(clone, "extra.json").isFile(), "the external item relocated into the clone");
        final Map<String, String> providers = providersOf(new File(clone, "app.json"));
        assertEquals(providers.get("ext"), "base.json", "the reference rewritten to the copy");
    }

    /**
     * The rename maintenance (binding: the bundle name is the link identity): rewriting the name
     * rewrites every importer's {@code bundle} field in the live partitions; isolated sources are
     * never touched.
     */
    @Test
    public void testRewriteImporterNamesProjectWide() throws Exception {
        // give the app bundle an import of base (path channel, project-relative)
        final File appFolder = new File(projectRoot, "json/app");
        final BundleDescriptor appDescriptor = SERVICE.loadBundleDescriptor(appFolder);
        appDescriptor.getImports().add(new BundleImport("base", null, "json/base", null));
        SERVICE.saveBundleDescriptor(appFolder, appDescriptor);
        // an isolated old world with a same-named import - must stay untouched
        write("myproject/old/.woodbundle.json", "{\"name\": \"oldbundle\", \"main\": \"o.json\", \"imports\": ["
                + "{\"bundle\": \"base\", \"version\": \"1.0\"}]}");
        write("myproject/old/o.json", "{}");
        write("myproject/.wood/project.json", "{\n  \"name\": \"myproject\",\n  \"roots\": [\n"
                + "    { \"name\": \"json\", \"type\": \"json\", \"path\": \"./json\" },\n"
                + "    { \"name\": \"oldstuff\", \"type\": \"isolated\", \"path\": \"./old\" }\n"
                + "  ]\n}\n");

        final int rewritten = ProjectImportsMaintenance.rewriteImporterNames(projectRoot, "base", "base2");

        assertEquals(rewritten, 1, "exactly the live importer entry rewritten");
        assertEquals(SERVICE.loadBundleDescriptor(appFolder).getImports().get(0).getBundle(), "base2");
        assertEquals(SERVICE.loadBundleDescriptor(new File(projectRoot, "old")).getImports().get(0).getBundle(),
                "base", "the isolated old world keeps its own wiring");
    }

    //
    // helpers
    //

    private void assertImport(BundleDescriptor descriptor, String bundle, String item) {
        for (BundleImport entry : descriptor.getImports()) {
            if (java.util.Objects.equals(entry.getBundle(), bundle)
                    && java.util.Objects.equals(entry.getItem(), item)) {
                return;
            }
        }
        throw new AssertionError("no import entry bundle=" + bundle + " item=" + item
                + " in " + descriptor.getImports());
    }

    private Map<String, String> providersOf(File json) throws Exception {
        final JsonNode root = JsonParserService.parse(json, JsonDebugLevel.SIMPLE).getRoot();
        final Map<String, String> providers = new LinkedHashMap<>();
        collectProviders(root, providers);
        return providers;
    }

    private void collectProviders(JsonNode node, Map<String, String> sink) {
        if (node == null) {
            return;
        }
        final Map<String, JsonNode> members = node.asObjectValues();
        if (members != null) {
            final JsonNode providers = members.get("_woodProviders");
            if (providers != null && providers.asArray() != null) {
                for (JsonNode p : providers.asArray()) {
                    final Map<String, JsonNode> pm = p.asObjectValues();
                    if (pm != null && pm.get("synonym") != null && pm.get("filename") != null) {
                        sink.put(pm.get("synonym").asText(), pm.get("filename").asText());
                    }
                }
            }
            for (JsonNode child : members.values()) {
                collectProviders(child, sink);
            }
            return;
        }
        if (node.asArray() != null) {
            for (JsonNode child : node.asArray()) {
                collectProviders(child, sink);
            }
        }
    }

    private List<String> woodLinksOf(File json) throws Exception {
        final JsonNode root = JsonParserService.parse(json, JsonDebugLevel.SIMPLE).getRoot();
        final List<String> links = new ArrayList<>();
        collectLinks(root, links);
        return links;
    }

    private void collectLinks(JsonNode node, List<String> sink) {
        if (node == null) {
            return;
        }
        final Map<String, JsonNode> members = node.asObjectValues();
        if (members != null) {
            final JsonNode link = members.get("_woodLink");
            if (link != null && link.asText() != null) {
                sink.add(link.asText());
            }
            for (JsonNode child : members.values()) {
                collectLinks(child, sink);
            }
            return;
        }
        if (node.asArray() != null) {
            for (JsonNode child : node.asArray()) {
                collectLinks(child, sink);
            }
        }
    }

    private void writeBundleDescriptor(String relativeFolder, String name, String main, String... moreFiles)
            throws IOException {
        final File folder = tempRoot.resolve(relativeFolder).toFile();
        final BundleDescriptor descriptor = new BundleDescriptor(name, main);
        for (String f : moreFiles) {
            descriptor.getFiles().add(f);
        }
        try {
            SERVICE.saveBundleDescriptor(folder, descriptor);
        } catch (Exception e) {
            throw new IOException("fixture failed: " + e.getMessage(), e);
        }
    }

    private void write(String relative, String content) throws IOException {
        final Path file = tempRoot.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }

}
