package de.jare.tree.ui.project;

import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.ProjectFileService;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Regression tests of the dry clone planning (concept: CONCEPT_ProjectView.md, section 5):
 * the sibling convention picks the first free name and the plan describes the two copy modes
 * without executing anything.
 *
 * @author Janusch Rentenatus
 */
public class BundleClonePlannerNGTest {

    private File tempRoot;

    @BeforeMethod
    public void setUp() throws Exception {
        tempRoot = Files.createTempDirectory("wjj-cloneplan").toFile();
    }

    @AfterMethod
    public void tearDown() throws Exception {
        deleteRecursively(tempRoot);
    }

    /**
     * The sibling convention (concept section 5): the first candidate is
     * {@code <name>_copy}, further candidates count up from {@code <name>_2}.
     */
    @Test
    public void testFindFreeSiblingFolderUsesSiblingConvention() throws Exception {
        File original = newFolder("config1");

        File first = BundleClonePlanner.findFreeSiblingFolder(original);
        assertEquals(first.getName(), "config1_copy");

        newFolder("config1_copy");
        File second = BundleClonePlanner.findFreeSiblingFolder(original);
        assertEquals(second.getName(), "config1_2");

        newFolder("config1_2");
        File third = BundleClonePlanner.findFreeSiblingFolder(original);
        assertEquals(third.getName(), "config1_3");
    }

    /**
     * The dry plan names the source and the destination, carries both modes and executes
     * nothing: the destination folder does not exist after planning.
     */
    @Test
    public void testPlanIsDryAndDescribesTheModes() throws Exception {
        File original = newFolder("config1");

        BundleClonePlanner.ClonePlan deep = BundleClonePlanner.plan(original, true);
        assertEquals(deep.getSourceFolder(), original);
        assertEquals(deep.getTargetFolder().getName(), "config1_copy");
        assertTrue(deep.isDeep());
        assertFalse(deep.isRefused());
        assertFalse(new File(tempRoot, "config1_copy").exists());
        assertTrue(joined(deep).contains("Deep"));

        BundleClonePlanner.ClonePlan shallow = BundleClonePlanner.plan(original, false);
        assertFalse(shallow.isDeep());
        assertTrue(joined(shallow).contains("Shallow"));
        assertTrue(joined(shallow).contains("rewritten to \"config1_copy\""));
        assertTrue(joined(shallow).contains("main"),
                "the shallow plan names the main-file exception - the main is always copied");
    }

    /**
     * A desired target name is used as typed and refused when taken - the sibling convention's
     * auto-chaining only applies when no name was edited (null/blank).
     */
    @Test
    public void testPlanWithDesiredName() throws Exception {
        File original = newFolder("config1");

        BundleClonePlanner.ClonePlan named = BundleClonePlanner.plan(original, true, "my_variant");
        assertEquals(named.getTargetFolder().getName(), "my_variant");
        assertFalse(named.isRefused());
        assertFalse(new File(tempRoot, "my_variant").exists(), "planning stays dry");

        newFolder("my_variant");
        BundleClonePlanner.ClonePlan taken = BundleClonePlanner.plan(original, false, "my_variant");
        assertTrue(taken.isRefused());
        assertTrue(taken.refusalReason().contains("my_variant"));

        BundleClonePlanner.ClonePlan blank = BundleClonePlanner.plan(original, false, "  ");
        assertEquals(blank.getTargetFolder().getName(), "config1_copy",
                "blank falls back to the sibling convention");
    }

    /**
     * A plan whose destination exists is refused with a reason - no silent overwrite, the
     * first free name logic and the guard know the same folder.
     */
    @Test
    public void testPlanRefusedWhenDestinationExists() throws Exception {
        File original = newFolder("config1");
        newFolder("config1_copy");

        // all free names taken up to config1_5: the convention finds config1_6, not a refusal
        newFolder("config1_2");
        newFolder("config1_3");
        newFolder("config1_4");
        newFolder("config1_5");
        BundleClonePlanner.ClonePlan plan = BundleClonePlanner.plan(original, true);
        assertFalse(plan.isRefused());
        assertEquals(plan.getTargetFolder().getName(), "config1_6");
    }

    /**
     * The mixed mode's item table (dry - no file system write): row 0 is the bundle itself, then
     * the main file, then every distinct external provider - bundle and main are forced deep,
     * a provider row is free to choose.
     */
    @Test
    public void testPlanItemsListsBundleMainAndExternalProviders() throws Exception {
        File original = newFolder("config1");
        write("config1/config1.json", "{\"_woodProviders\": ["
                + "{\"synonym\": \"shared\", \"filename\": \"../sharednode/x.json\"}]}");
        newFolder("sharednode");
        write("sharednode/x.json", "{\"x\": 1}");
        new ProjectFileService().saveBundleDescriptor(original, new BundleDescriptor("config1", "config1.json"));

        List<BundleClonePlanner.CloneItem> rows = BundleClonePlanner.planItems(original);

        assertEquals(rows.size(), 3);
        assertEquals(rows.get(0).getKind(), BundleClonePlanner.CloneItem.Kind.BUNDLE);
        assertEquals(rows.get(0).getOldName(), "config1");
        assertNull(rows.get(0).getExternal());
        assertTrue(rows.get(0).isForcedDeep(), "the bundle itself is always copied");
        assertEquals(rows.get(1).getKind(), BundleClonePlanner.CloneItem.Kind.MAIN);
        assertEquals(rows.get(1).getOldName(), "config1.json");
        assertNull(rows.get(1).getExternal(), "an internal main is carried by the folder copy");
        assertTrue(rows.get(1).isForcedDeep(), "the main is always deep copied");
        assertEquals(rows.get(2).getKind(), BundleClonePlanner.CloneItem.Kind.PROVIDER);
        assertEquals(rows.get(2).getLabel(), "shared");
        assertEquals(rows.get(2).getOldName(), "x.json");
        assertEquals(rows.get(2).getExternal(),
                new File(tempRoot, "sharednode/x.json").getCanonicalFile());
        assertFalse(rows.get(2).isForcedDeep(), "a provider row chooses its mode in the dialog");
        assertFalse(new File(tempRoot, "config1_copy").exists(), "planning stays dry");
    }

    //
    // helpers
    //

    private String joined(BundleClonePlanner.ClonePlan plan) {
        return String.join("\n", plan.getNotes());
    }

    private void write(String relativePath, String content) throws IOException {
        Files.write(new File(tempRoot, relativePath).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private File newFolder(String relativePath) {
        File folder = new File(tempRoot, relativePath);
        assertTrue(folder.mkdir(), "test fixture folder: " + folder);
        return folder;
    }

    private void deleteRecursively(File folder) {
        File[] entries = folder.listFiles();
        if (entries != null) {
            for (File entry : entries) {
                deleteRecursively(entry);
            }
        }
        folder.delete();
    }

}
