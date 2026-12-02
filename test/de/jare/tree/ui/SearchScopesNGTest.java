/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.model.JackTreeModel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JTree;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * Tests for the search scopes (concept CONCEPT_SearchScopes.md): the per-row fallback chain
 * (item source wins, else the result-wide default), the bundle-wide search with per-row
 * sources and file labels, and the project-wide worker (open tab searched live and wins the
 * dedup, closed file scanned via transient DOM with jsonPath, duplicate file listed once).
 *
 * @author Janusch Rentenatus
 */
public class SearchScopesNGTest {

    private static Path tempDir;

    @BeforeClass
    public static void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("search-scopes");
    }

    @AfterClass
    public static void removeTempDir() throws IOException {
        if (tempDir != null) {
            try (var walk = Files.walk(tempDir)) {
                for (Path child : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    private static EditTree importTree(String json) throws Exception {
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(json, JsonDebugLevel.SIMPLE), "this");
    }

    private static TreeFocusComponent editorStub(JackMasterControl master, JackTreeModel model) {
        final JTree tree = new JTree(model);
        return new TreeFocusComponent() {
            @Override
            public JTree getTree() {
                return tree;
            }

            @Override
            public JackTreeModel getModel() {
                return model;
            }

            @Override
            public JackMasterControl getJackMaster() {
                return master;
            }
        };
    }

    /**
     * Fallback chain: the result-wide default source applies to rows without their own source;
     * a row's own source wins (CONCEPT_SearchScopes.md §2).
     */
    @Test
    public void perRowSourceFallbackChain() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree treeA = importTree("{\"needle\": 1}");
        final EditTree treeB = importTree("{\"needle\": 2}");
        final TreeFocusComponent editorA = editorStub(master, new JackTreeModel(treeA));
        final TreeFocusComponent editorB = editorStub(master, new JackTreeModel(treeB));

        final List<SearchResultItem> items = new ArrayList<>();
        items.add(new SearchResultItem(null, "", null, null, null));      // inherits default
        items.add(new SearchResultItem(null, "", editorB, null, null));     // own source wins
        final SearchResults results = SearchResults.ofItems("Search (bundle): x", items, editorA);

        assertSame(results.getSource(), editorA, "default source is the fallback");
        assertNull(results.getItems().get(0).getSource(), "row without source inherits the default");
        assertSame(results.getItems().get(1).getSource(), editorB, "row source wins over the default");
    }

    /**
     * Bundle-wide search: hits in every bundle tree carry that tree's editor as row source and
     * the file label; the result-wide default stays the active editor.
     */
    @Test
    public void bundleScopeSearchCarriesPerRowSourceAndFile() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final String bFile = tempDir.resolve("B.json").toAbsolutePath().toString()
                .replace("\\", "\\\\").replace("\"", "\\\"");
        Files.writeString(tempDir.resolve("B.json"), "{\"shared\": {\"_woodObjectId\": \"5\", \"text\": \"needleB\"}}");
        final String aFile = tempDir.resolve("A.json").toAbsolutePath().toString()
                .replace("\\", "\\\\").replace("\"", "\\\"");
        Files.writeString(tempDir.resolve("A.json"),
                "{\"_woodProviders\": [{\"synonym\": \"dep\", \"filename\": \"" + bFile + "\"}],"
                        + " \"ref\": {\"_woodLink\": \"dep::5\"}, \"own\": \"needleA\"}");

        final EditTree treeA = JsonTreeConverter.fromJsonFile(tempDir.resolve("A.json").toFile());
        final EditTree treeB = JsonTreeConverter.fromJsonFile(tempDir.resolve("B.json").toFile());
        final TreeFocusComponent editorA = editorStub(master, new JackTreeModel(treeA));
        final TreeFocusComponent editorB = editorStub(master, new JackTreeModel(treeB));

        final SearchToolbar toolbar = new SearchToolbar(master);
        toolbar.setCurrentEditor(editorA);
        toolbar.setBundleEditorsSupplier(() -> List.of(editorA, editorB));

        final SearchToolbar.SearchCriteria criteria = new SearchToolbar.SearchCriteria("", "needle*", "", "");
        final SearchResults results = toolbar.runSearch(criteria, SearchToolbar.SearchScope.BUNDLE);

        assertNotNull(results);
        assertTrue(results.getSearchText().contains("bundle"), results.getSearchText());
        assertSame(results.getSource(), editorA, "default source = active editor");
        assertEquals(results.getResultCount(), 2, "needleA in A + needleB in B");
        for (SearchResultItem item : results.getItems()) {
            assertNotNull(item.getSource(), "every row carries its own editor");
            assertNotNull(item.getFile(), "every row carries its file label");
        }
        final List<String> files = results.getItems().stream().map(i -> i.getFile().getName()).toList();
        assertTrue(files.contains("A.json") && files.contains("B.json"), files.toString());
        final SearchResultItem bHit = results.getItems().stream()
                .filter(i -> i.getFile().getName().equals("B.json")).findFirst().orElseThrow();
        assertSame(bHit.getSource(), editorB, "the B hit navigates to B's tab");
    }

    /**
     * Project-wide worker: the open file is searched live (row with editor source, deduped), the
     * closed file via transient DOM scan (row with file + jsonPath), a file listed twice yields
     * one hit.
     */
    @Test
    public void projectWorkerScansOpenTabLiveAndClosedFileViaDomWithDedup() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        // open tab file
        final Path openJson = tempDir.resolve("open.json");
        Files.writeString(openJson, "{\"needle\": \"openHit\"}");
        final EditTree openTree = JsonTreeConverter.fromJsonFile(openJson.toFile());
        final TreeFocusComponent openEditor = editorStub(master, new JackTreeModel(openTree));
        // closed file
        final Path closedJson = tempDir.resolve("closed.json");
        Files.writeString(closedJson, "{\"obj\": {\"needle\": \"closedHit\", \"other\": 1}}");

        final SearchToolbar toolbar = new SearchToolbar(master);
        final SearchToolbar.SearchCriteria criteria = new SearchToolbar.SearchCriteria("needle", "", "", "");
        final List<java.io.File> files = List.of(openJson.toFile(), closedJson.toFile(), closedJson.toFile());
        final AtomicReference<List<SearchResultItem>> done = new AtomicReference<>();
        final String openCanonical = openJson.toFile().getCanonicalPath();
        final ProjectSearchWorker worker = new ProjectSearchWorker(criteria, files,
                f -> {
                    try {
                        return f.getCanonicalPath().equals(openCanonical) ? openEditor : null;
                    } catch (Exception e) {
                        return null;
                    }
                },
                toolbar::searchTree, done::set, d -> { });

        final List<SearchResultItem> items = worker.doInBackground();

        assertEquals(items.size(), 2, "open hit + closed hit, duplicate file entry deduped: " + items.size());
        final SearchResultItem openHit = items.stream().filter(i -> i.getSource() == openEditor).findFirst().orElseThrow();
        assertEquals(openHit.getFile().getName(), "open.json");
        assertNotNull(openHit.getNode(), "open tab hit is a live node");
        final SearchResultItem closedHit = items.stream().filter(i -> i.getSource() == null).findFirst().orElseThrow();
        assertNull(closedHit.getNode(), "closed file hit has no swing node yet");
        assertEquals(closedHit.getFile().getName(), "closed.json");
        assertEquals(closedHit.getJsonPath(), List.of("obj", "needle"), closedHit.getJsonPath().toString());
    }

    /**
     * Cancel before start: the worker collects nothing.
     */
    @Test
    public void projectWorkerCancelStopsCollection() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final Path f = tempDir.resolve("c.json");
        Files.writeString(f, "{\"needle\": 1}");
        final SearchToolbar toolbar = new SearchToolbar(master);
        final ProjectSearchWorker worker = new ProjectSearchWorker(
                new SearchToolbar.SearchCriteria("needle", "", "", ""),
                List.of(f.toFile()), file -> null, toolbar::searchTree, r -> { }, d -> { });
        worker.cancel(true);
        assertTrue(worker.doInBackground().isEmpty(), "cancelled worker collects nothing");
    }

    /**
     * The result panel shows the File column (7 columns) with the file name for multi-scope rows
     * and empty for active-tab rows.
     */
    @Test
    public void resultPanelShowsFileColumn() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree tree = importTree("{\"needle\": 1}");
        final TreeFocusComponent editor = editorStub(master, new JackTreeModel(tree));
        final SearchToolbar toolbar = new SearchToolbar(master);
        toolbar.setCurrentEditor(editor);
        final SearchResults single = toolbar.runSearch(
                new SearchToolbar.SearchCriteria("needle", "", "", ""), SearchToolbar.SearchScope.ACTIVE_TAB);
        assertNotNull(single);

        final List<SearchResultItem> items = new ArrayList<>();
        items.add(new SearchResultItem(single.getItems().get(0).getNode(), "", editor,
                tempDir.resolve("open.json").toFile(), null));
        final SearchResults multi = SearchResults.ofItems("Search (project): needle", items, editor);

        final SearchResultPanel panel = new SearchResultPanel(master);
        panel.onSearch(null, multi);
        assertEquals(panel.getResultColumnCount(), 7);
        assertEquals(panel.getResultValueAt(0, 6), "open.json", "File column filled for multi-scope row");

        panel.onSearch(null, single);
        assertEquals(panel.getResultValueAt(0, 6), "", "File column empty for active-tab row");
    }

    /**
     * File hits (node == null, project-wide search) render without NPE: Name = last jsonPath
     * segment, Path = member-key path, File = file name; sorting over such rows must not NPE
     * either (regression: getValueAt/sort used to dereference the null node).
     */
    @Test
    public void resultPanelRendersFileHitRowsAndSortsThemWithoutNpe() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree tree = importTree("{\"needle\": 1}");
        final TreeFocusComponent editor = editorStub(master, new JackTreeModel(tree));

        final List<SearchResultItem> items = new ArrayList<>();
        items.add(new SearchResultItem(null, "", null,
                tempDir.resolve("closed.json").toFile(), List.of("obj", "needle")));
        items.add(new SearchResultItem(null, "", null,
                tempDir.resolve("other.json").toFile(), List.of("a", "b")));
        final SearchResults project = SearchResults.ofItems("Search (project): needle", items, editor);

        final SearchResultPanel panel = new SearchResultPanel(master);
        panel.onSearch(null, project);

        assertEquals(panel.getResultColumnCount(), 7);
        assertEquals(panel.getResultValueAt(0, 0), "needle", "Name = last jsonPath segment");
        assertEquals(panel.getResultValueAt(0, 4), "/obj/needle", "Path = member-key path");
        assertEquals(panel.getResultValueAt(0, 6), "closed.json", "File column");
        assertNull(panel.getResultValueAt(0, 1), "Value has no meaning for a file hit");

        // sorting must not NPE on the null nodes
        panel.applySort(6, true);
        assertEquals(panel.getResultValueAt(0, 6), "closed.json", "sorted by File ascending");
        panel.applySort(0, true);
        assertEquals(panel.getResultValueAt(0, 0), "b", "sorted by Name ascending over file hits");
    }
}
