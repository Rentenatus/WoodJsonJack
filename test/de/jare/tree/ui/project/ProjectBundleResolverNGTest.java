/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.BundleImport;
import de.jare.jsoncasted.project.BundleImportResolver.Channel;
import de.jare.jsoncasted.project.ProjectFileService;
import de.jare.jsoncasted.project.ResolvedBundle;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Regression tests of the project-side {@link ProjectBundleResolver} (concept
 * docs/concepts/CONCEPT_ProjectImports.md, PLAN_ProjectImports.md phase 3): the resolver binds
 * jsonCasted's resolution engine to the open project root, and a bundle opened through it wires
 * the descriptor imports - cross-bundle {@code bundleName::id} links resolve in the edit session,
 * unresolved imports arrive as warnings.
 *
 * @author Janusch Rentenatus
 */
public class ProjectBundleResolverNGTest {

    private static final ProjectFileService SERVICE = new ProjectFileService();

    private Path tempRoot;
    private File projectRoot;
    private File repositoryRoot;
    private ProjectBundleResolver resolver;
    private EditBundle bundle;

    @BeforeMethod
    public void setUp() throws IOException {
        tempRoot = Files.createTempDirectory("wjj-projectresolver");
        projectRoot = tempRoot.resolve("myproject").toFile();
        repositoryRoot = tempRoot.resolve("repository").toFile();
        assertTrue(projectRoot.mkdirs());
        assertTrue(repositoryRoot.mkdirs());
        write("myproject/.wood/project.json", "{\n  \"name\": \"myproject\",\n  \"roots\": [\n"
                + "    { \"name\": \"json\", \"type\": \"json\", \"path\": \"./json\" }\n"
                + "  ]\n}\n");
        resolver = new ProjectBundleResolver(projectRoot, repositoryRoot);
    }

    @AfterMethod
    public void tearDown() throws IOException {
        if (bundle != null) {
            bundle.close();
            bundle = null;
        }
        if (tempRoot != null) {
            try (var walk = Files.walk(tempRoot)) {
                for (Path child : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    /**
     * The resolver interface: the channel of a path import, the project-local name search over
     * the live partitions only.
     */
    @Test
    public void testResolveChannelsAndNameSearch() throws Exception {
        newBundle("myproject/json/base", "base", null, "base.json",
                "{\"shared\": {\"_woodObjectId\": \"7\", \"text\": \"B\"}}");

        final ResolvedBundle pathHit = resolver.resolve(new BundleImport("base", null, "json/base", null));
        assertTrue(pathHit.isResolved());
        assertEquals(pathHit.channel(), Channel.PATH);
        assertEquals(pathHit.bundleFolder().getCanonicalPath(),
                new File(projectRoot, "json/base").getCanonicalPath());

        final ResolvedBundle localHit = resolver.resolve(new BundleImport("base", null, null, "1.0"));
        assertEquals(localHit.channel(), Channel.PROJECT_LOCAL);

        final ResolvedBundle ghost = resolver.resolve(new BundleImport("ghost", null, null, "9.9"));
        assertEquals(ghost.channel(), Channel.UNRESOLVED);
        assertNotNull(ghost.problem());

        assertTrue(resolver.findBundleByName("base").isPresent(), "live name search finds base");
        assertTrue(resolver.findBundleByName("ghost").isEmpty());
        assertEquals(resolver.getProjectRoot(), projectRoot);
    }

    /**
     * The wiring integration: a bundle opened through the project resolver converts the imported
     * bundle's main into a shared edit tree and the cross-bundle link resolves.
     */
    @Test
    public void testOpenThroughProjectResolverWiresImport() throws Exception {
        newBundle("myproject/json/base", "base", null, "base.json",
                "{\"shared\": {\"_woodObjectId\": \"7\", \"text\": \"B\"}}");
        final File app = newBundle("myproject/json/app", "app",
                new BundleImport("base", null, "json/base", null), "app.json",
                "{\"_woodObjectId\": \"1\", \"ref\": {\"_woodLink\": \"base::7\"}}");

        bundle = EditBundle.open(new File(app, "app.json"), resolver);

        assertNotNull(bundle.findBySynonym("base"), "the imported main is a shared session tree");
        final EditNodeAbstract linkTarget = bundle.resolveLink("base::7");
        assertNotNull(linkTarget, "the cross-bundle link resolves");
        assertEquals(linkTarget.getObjektId(), "7");
        assertTrue(bundle.getWarnings().isEmpty(), "clean wiring: " + bundle.getWarnings());
    }

    /**
     * Unresolved stays soft in the UI path too: the session opens, the warning is there, the
     * link dangles - nothing is destroyed.
     */
    @Test
    public void testUnresolvedImportWarnsInSession() throws Exception {
        final File app = newBundle("myproject/json/app", "app",
                new BundleImport("ghost", null, null, "9.9"), "app.json",
                "{\"_woodObjectId\": \"1\", \"ref\": {\"_woodLink\": \"ghost::7\"}}");

        bundle = EditBundle.open(new File(app, "app.json"), resolver);

        assertNull(bundle.findBySynonym("ghost"));
        assertEquals(bundle.getWarnings().size(), 1);
        assertTrue(bundle.getWarnings().get(0).contains("Unresolved import 'ghost'"),
                bundle.getWarnings().get(0));
        assertNull(bundle.resolveLink("ghost::7"));
    }

    //
    // helpers
    //

    private File newBundle(String relativePath, String name, BundleImport importEntry,
            String mainFile, String mainContent) throws IOException {
        final File folder = tempRoot.resolve(relativePath).toFile();
        assertTrue(folder.mkdirs(), "fixture folder: " + relativePath);
        write(relativePath + "/" + mainFile, mainContent);
        final BundleDescriptor descriptor = new BundleDescriptor(name, mainFile);
        if (importEntry != null) {
            descriptor.getImports().add(importEntry);
        }
        try {
            SERVICE.saveBundleDescriptor(folder, descriptor);
        } catch (Exception e) {
            throw new IOException("fixture failed: " + e.getMessage(), e);
        }
        return folder;
    }

    private void write(String relative, String content) throws IOException {
        final Path file = tempRoot.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }

}
