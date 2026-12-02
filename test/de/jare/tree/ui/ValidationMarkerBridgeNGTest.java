/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.editor.command.RenameNodeCommand;
import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.editor.events.HistoryManager;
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
import javax.swing.JTree;
import javax.swing.tree.DefaultMutableTreeNode;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * Tests for the validation marker bridge (concept CONCEPT_ValidationMarkers.md): a dangling
 * link produces a marker row whose Message column carries the diagnostic, a clean tree
 * produces none, a bundle-resolvable cross-provider link is NOT dangling on session level,
 * the result panel shows the Message column, and a history event triggers a debounced
 * revalidation.
 *
 * @author Janusch Rentenatus
 */
public class ValidationMarkerBridgeNGTest {

    private static Path tempDir;

    @BeforeClass
    public static void createTempDir() throws IOException {
        tempDir = Files.createTempDirectory("validation-markers");
    }

    @AfterClass
    public static void removeTempDir() throws IOException {
        if (tempDir != null) {
            for (Path child : Files.list(tempDir).toList()) {
                Files.deleteIfExists(child);
            }
            Files.deleteIfExists(tempDir);
        }
    }

    private static EditTree importTree(String json) throws Exception {
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(json, JsonDebugLevel.SIMPLE), "this");
    }

    /** Minimal editor stub: a JTree over the given model. */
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

            @Override
            public boolean isReadonly() {
                return false;
            }
        };
    }

    /**
     * A dangling link (this::99) yields one marker row with the diagnostic in the message.
     */
    @Test
    public void danglingLinkProducesMarkerRowWithMessage() throws Exception {
        final EditTree tree = importTree("{\"ref\": {\"_woodLink\": \"this::99\"}}");
        final JackTreeModel model = new JackTreeModel(tree);
        final TreeFocusComponent source = editorStub(new JackMasterControl(), model);

        final SearchResults results = ValidationMarkerBridge.validateTree(tree, model, source, null);

        assertTrue(results.getSearchText().contains("1 errors"), results.getSearchText());
        assertEquals(results.getResultCount(), 1);
        final DefaultMutableTreeNode row = results.getResults().get(0);
        final EditNode node = (EditNode) row.getUserObject();
        final String message = results.getMessageFor(node);
        assertTrue(message.contains("woodlink.dangling"), message);
        assertTrue(message.contains("this::99"), message);
        assertTrue(message.startsWith("ERROR"), message);
    }

    /**
     * A clean tree has no markers.
     */
    @Test
    public void cleanTreeHasNoMarkers() throws Exception {
        final EditTree tree = importTree("{\"a\": 1}");
        final JackTreeModel model = new JackTreeModel(tree);
        final SearchResults results = ValidationMarkerBridge.validateTree(tree, model,
                editorStub(new JackMasterControl(), model), null);
        assertTrue(results.getSearchText().contains("0 errors"), results.getSearchText());
        assertEquals(results.getResultCount(), 0);
    }

    private static String write(String name, String content) throws IOException {
        final Path file = tempDir.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file.toAbsolutePath().toString().replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String provider(String synonym, String path) {
        return "{\"synonym\": \"" + synonym + "\", \"filename\": \"" + path + "\"}";
    }

    private static String box(String... lines) {
        return "\"_woodProviders\": [" + String.join(", ", lines) + "]";
    }

    /**
     * Cross-provider link dep::5 resolves on session level: the tree-local dangling
     * diagnostic is filtered, no marker row appears.
     */
    @Test
    public void bundleResolvableLinkIsNotDangling() throws Exception {
        final String b = write("B.json", "{\"shared\": {\"_woodObjectId\": \"5\", \"text\": \"B\"}}");
        final String a = write("A.json", "{" + box(provider("dep", b))
                + ", \"ref\": {\"_woodLink\": \"dep::5\"}}");
        write("P.json", "{" + box(provider("subA", a)) + ", \"anything\": 1}");
        final EditBundle bundle = EditBundle.open(tempDir.resolve("P.json").toFile());

        final EditTree aTree = bundle.findBySynonym("subA");
        final JackTreeModel model = new JackTreeModel(aTree);
        final SearchResults results = ValidationMarkerBridge.validateTree(aTree, model,
                editorStub(new JackMasterControl(), model), bundle);

        for (DefaultMutableTreeNode row : results.getResults()) {
            final EditNode node = (EditNode) row.getUserObject();
            assertFalse(results.getMessageFor(node).contains("woodlink.dangling"),
                    "bundle-resolvable link must not be a marker: " + results.getMessageFor(node));
        }
        bundle.close();
    }

    /**
     * The result panel renders the Message column (6 columns) with the diagnostic text.
     */
    @Test
    public void resultPanelShowsMessageColumn() throws Exception {
        final EditTree tree = importTree("{\"ref\": {\"_woodLink\": \"this::99\"}}");
        final JackTreeModel model = new JackTreeModel(tree);
        final SearchResults results = ValidationMarkerBridge.validateTree(tree, model,
                editorStub(new JackMasterControl(), model), null);

        final SearchResultPanel panel = new SearchResultPanel(new JackMasterControl());
        panel.onSearch(null, results);

        assertEquals(panel.getResultColumnCount(), 7, "Name, Value, Type, Status, Path, Message, File");
        final Object message = panel.getResultValueAt(0, 5);
        assertNotNull(message);
        assertTrue(message.toString().contains("woodlink.dangling"), message.toString());
        assertEquals(panel.getResultValueAt(0, 6), "", "File column empty for single-scope results");
    }

    /**
     * A command on the tab's history triggers a (debounced, here flushed) revalidation that
     * fires into the registered listeners.
     */
    @Test
    public void historyEventTriggersRevalidation() throws Exception {
        final JackMasterControl master = new JackMasterControl();
        final EditTree tree = importTree("{\"matrix\": 5}");
        final JackTreeModel model = new JackTreeModel(tree);
        final TreeFocusComponent editor = editorStub(master, model);
        master.setActiveEditor(editor, this);

        final ValidationMarkerBridge bridge = new ValidationMarkerBridge(master);
        bridge.setRevalidateDelayMs(60_000);
        final List<SearchResults> fired = new ArrayList<>();
        bridge.addSearchListener((criteria, results) -> fired.add(results));

        final HistoryManager hm = new HistoryManager(tree);
        hm.addListener(bridge);
        final EditNodeProperty matrix = (EditNodeProperty) tree.getRoot().getChildAt(0);
        hm.execute(new RenameNodeCommand(matrix, "matrix99"));

        assertTrue(fired.isEmpty(), "debounced: nothing fired yet");
        bridge.flush();
        assertEquals(fired.size(), 1, "flush fires the revalidation result");
        assertTrue(fired.get(0).getSearchText().startsWith("Validation:"), fired.get(0).getSearchText());
    }
}
