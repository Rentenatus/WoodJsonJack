/* <copyright>
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.events.ChangeRecorder;
import de.jare.jsoncasted.editor.events.HistoryEvent;
import de.jare.jsoncasted.editor.events.HistoryListener;
import de.jare.jsoncasted.editor.events.HistoryManager;
import de.jare.jsoncasted.lang.JsonNode;
import de.jare.jsoncasted.io.JsonParseException;
import de.jare.jsoncasted.io.JsonWriteException;
import de.jare.jsoncasted.model.descriptor.JsonModelDescriptor;
import static de.jare.jsoncasted.lang.JsonTerms.SELF_SYNONYM;
import static de.jare.jsoncasted.lang.JsonTerms.THIS_SYNONYM;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.control.JackUndoManager;
import de.jare.tree.control.listeners.ParseProblemsListener;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.listeners.TreeFocusListener;
import de.jare.tree.control.model.JackTreeModel;
import de.jare.tree.settings.SettingsService;
import de.jare.tree.settings.WoodSettings;
import de.jare.tree.settings.theme.LafCatalog;
import de.jare.tree.settings.theme.ThemeSuite;
import de.jare.tree.ui.settings.PreferencesDialog;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import javax.swing.tree.DefaultMutableTreeNode;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.*;

public class WoodWindow extends JFrame {

    // Bottom tab constants
    private static final String TAB_ATTRIBUTES = "Attributes";
    private static final String TAB_FIELDS = "Object";
    private static final String TAB_JACK_UNDO = "Jack Undo";
    private static final String TAB_KI_ASSISTANT = "AI Assistant";
    private static final String TAB_JACK_CLIPBOARD = "Jack Clipboard";
    private static final String TAB_SEARCH_RESULT = "Search result";
    private static final String TAB_FAST_LOG = "Fast Log";

    private final JackMasterControl jackmaster;
    private final JTabbedPane centerTabs;
    private final JackEditTreeContainer editorTree1;
    private final JackEditTreeContainer editorTree2;
    private final SettingsService settingsService;
    private final de.jare.tree.settings.project.ProjectHistory projectHistory;    private final WoodSettings settings;
    private final ThemeSuite themeSuite;
    private final List<JackEditTreeContainer> editorTrees = new ArrayList<>();
    private final Map<JackEditTreeContainer, File> editorFiles = new HashMap<>();
    // the loaded tabs' scroll panes and base titles - the closable headers carry the titles, the OUTDATED
    // markers rewrite them (concept doc/JSON_BUNDLE.md phase 4)
    private final Map<JackEditTreeContainer, JScrollPane> containerPanes = new HashMap<>();
    private final Map<JackEditTreeContainer, String> containerTitles = new HashMap<>();
    private PreferencesDialog preferencesDialog;
    private final List<Consumer<Boolean>> darkModeListeners = new ArrayList<>();
    // History/EventBus holds listeners only weakly (Orator) - keep strong refs here or the
    // change propagation listener would be garbage collected
    private final List<HistoryListener> changePropagationListeners = new ArrayList<>();
    // the change-model journal recorder of each loaded tab (concept docs/koncepts/CONCEPT_ModelEditor.md)
    private final Map<JackEditTreeContainer, ChangeRecorder> changeRecorders = new HashMap<>();
    // history manager of a tab -> its left editor; lets the ValidationMarkerBridge resolve the
    // edited tab from the history event's source (background tabs incl. bundle propagation)
    private final Map<HistoryManager, TreeFocusComponent> historyEditors = new IdentityHashMap<>();
    private JackClipboardPanel jackClipboardPanel;
    private JackUndoPanel jackPanel;
    private SearchResultPanel searchResultPanel;
    // validation markers as a search-result view (concept CONCEPT_ValidationMarkers.md)
    private ValidationMarkerBridge validationMarkerBridge;
    private JackFastLogPanel fastLogPanel;
    // The bundle session of the editor (concept doc/JSON_BUNDLE.md): null when no bundle session is open
    private EditBundle editBundle;
    // The project sidebar: the projection of the open wood project (concept: docs/koncepts/CONCEPT_ProjectView.md)
    private final de.jare.tree.ui.project.ProjectSidebar projectSidebar;
    // One shared instance for all save/diff actions of the window (the tab popup and the menu act together)
    private JackMainActions mainActions;
    private final TreeFocusListener treeFocusListener;
    // The orator of the master control holds its listeners via weak references
    // only: the field keeps the listener reachable, otherwise the garbage
    // collector silently deregisters it.
    private final ParseProblemsListener parseProblemsListener;

    public WoodWindow() {
        settingsService = new SettingsService();
        WoodSettings loaded = settingsService.loadWoodSettings(false);
        WoodSettings.INSTANCE.adopt(loaded);
        settings = WoodSettings.INSTANCE;
        themeSuite = settingsService.loadThemeSuite(false);
        settings.useThemeSuite(themeSuite);
        jackmaster = new JackMasterControl();
        projectHistory = settingsService.loadProjectHistory();

        setTitle("Wood Json Studio");
        setSize(1200, 800);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLayout(new BorderLayout());

        JackMainMenu bar = new JackMainMenu(this, jackmaster);
        setJMenuBar(bar);

        JSplitPane horizontalSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        JSplitPane verticalSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT);

        // Left: project sidebar (concept: docs/koncepts/CONCEPT_ProjectView.md section 8) - the projection
        // of .wood/project.json: partitions on level 1, physical structure below, lazy loading.
        projectSidebar = new de.jare.tree.ui.project.ProjectSidebar(this);
        projectSidebar.setPreferredSize(new Dimension(250, 0));
        horizontalSplit.setLeftComponent(projectSidebar);

        // Center: editor tabs + upper toolbar
        centerTabs = new JTabbedPane();

        editorTree1 = new JackEditTreeContainer(jackmaster, "Root1", "Scene1", "Character1", "Scene2", "Character2", "Scene3", "Character3");
        editorTree2 = new JackEditTreeContainer(jackmaster, "Root2", "Scene4", "Character4", "Scene5", "Character6", "Scene7");

        editorTrees.add(editorTree1);
        editorTrees.add(editorTree2);

        centerTabs.addTab("Tree Editor 1", wrapEditor(editorTree1));
        centerTabs.addTab("Tree Editor 2", wrapEditor(editorTree2));

        editorTree1.setReadonly(true);

        // create the Jack clipboard panel
        jackClipboardPanel = new JackClipboardPanel(jackmaster.getClipboardManager(), editorTree2.getLeftTree());

        // upper toolbar above the editor tabs
        JPanel upperToolbar = new JackUpperToolbar(jackmaster);

        JPanel centerPanel = new JPanel(new BorderLayout());
        centerPanel.add(upperToolbar, BorderLayout.NORTH);
        centerPanel.add(centerTabs, BorderLayout.CENTER);

        horizontalSplit.setRightComponent(centerPanel);

        // tab change controls the active editor and pauses timers of inactive tabs
        centerTabs.addChangeListener(e -> {
            int idx = centerTabs.getSelectedIndex();
            for (int i = 0; i < editorTrees.size(); i++) {
                JackEditTreeContainer container = editorTrees.get(i);
                boolean active = (i == idx);
                container.getLeftTree().setParseTimerActive(active);
                container.getRightTree().setParseTimerActive(active);
            }
            if (idx >= 0 && idx < editorTrees.size()) {
                JackEditTreeContainer container = editorTrees.get(idx);
                jackmaster.setActiveEditor(container.getLeftTree(), this);
            }
            refreshOutdatedMarkers();
        });

        treeFocusListener = new TreeFocusListener() {
            @Override
            public void onEditorSelected(TreeFocusComponent editor, Object trigger) {
                if (editor == null) {
                    return;
                }
                // Find the tab containing this editor
                for (int i = 0; i < editorTrees.size(); i++) {
                    JackEditTreeContainer container = editorTrees.get(i);
                    if (container.getLeftTree() == editor || container.getRightTree() == editor) {
                        centerTabs.setSelectedIndex(i);
                        break;
                    }
                }
            }
        };

        // Editor-Wechsel steuert Tab-Auswahl
        jackmaster.addSelectionListener(7, treeFocusListener);

        // initial
        jackmaster.setActiveEditor(editorTree1.getLeftTree(), this);

        JackEditPopup jackPopup = new JackEditPopup(jackmaster);

        JackEditPopup.installOn(editorTree1.getLeftTree().getTree(), jackPopup);
        JackEditPopup.installOn(editorTree1.getRightTree().getTree(), jackPopup);

        JackEditPopup.installOn(editorTree2.getLeftTree().getTree(), jackPopup);
        JackEditPopup.installOn(editorTree2.getRightTree().getTree(), jackPopup);

        // Bottom: tabs + bottom toolbar
        JTabbedPane bottomTabs = new JTabbedPane();
        bottomTabs.addTab(TAB_ATTRIBUTES, new JsonJackAttributesPane(jackmaster, this));
        bottomTabs.addTab(TAB_FIELDS, new JsonJackObjectPane(jackmaster, this));
        bottomTabs.addTab(TAB_FAST_LOG, createFastLogPanel());
        bottomTabs.addTab(TAB_JACK_UNDO, createJackUndoPanel());
        bottomTabs.addTab(TAB_KI_ASSISTANT, createKIAssistant());
        bottomTabs.addTab(TAB_JACK_CLIPBOARD, createJackClipboardPanel());
        bottomTabs.addTab(TAB_SEARCH_RESULT, createSearchResultPanel());

        SearchToolbar searchToolbar = new SearchToolbar(jackmaster);
        searchToolbar.setCurrentEditor(editorTree1.getLeftTree());

        // Register search result panel as TreeFocusListener to handle node selection
        jackmaster.addSelectionListener(6, searchResultPanel);

        // Register search listener to display results in Search result tab
        searchToolbar.addSearchListener(searchResultPanel);

        // Register search listener to switch to Search result tab when search is performed
        searchToolbar.addSearchListener((criteria, results) -> {
            bottomTabs.setSelectedIndex(bottomTabs.indexOfTab(TAB_SEARCH_RESULT));
        });

        // Validation markers use the same result view: switch to the Search result tab on results
        if (validationMarkerBridge != null) {
            validationMarkerBridge.addSearchListener((criteria, results) -> {
                bottomTabs.setSelectedIndex(bottomTabs.indexOfTab(TAB_SEARCH_RESULT));
            });
        }

        // Search scopes (concept CONCEPT_SearchScopes.md): bundle editors + project files suppliers,
        // open-tab lookup for dedup, and file navigation for project-wide hits
        searchToolbar.setBundleEditorsSupplier(this::bundleEditors);
        searchToolbar.setProjectFilesSupplier(this::projectFiles);
        searchToolbar.setOpenTabLookup(this::editorForFile);
        searchResultPanel.setFileNavigationHandler(this::openFileAndSelect);

        // Register parse problems listener to display problems in the Search result tab
        jackmaster.addParseProblemsListener(searchResultPanel);

        // Switch to Search result tab when parse problems are published
        parseProblemsListener = (source, nodes) -> {
            bottomTabs.setSelectedIndex(bottomTabs.indexOfTab(TAB_SEARCH_RESULT));
        };
        jackmaster.addParseProblemsListener(parseProblemsListener);

        JPanel bottomPanel = new JPanel(new BorderLayout());
        bottomPanel.add(searchToolbar, BorderLayout.NORTH);
        bottomPanel.add(bottomTabs, BorderLayout.CENTER);

        verticalSplit.setTopComponent(horizontalSplit);
        verticalSplit.setBottomComponent(bottomPanel);

        horizontalSplit.setDividerLocation(300);
        verticalSplit.setDividerLocation(600);

        add(verticalSplit, BorderLayout.CENTER);

        // Properties an Selection-Orator h?ngen
        setLocationRelativeTo(null);
        setVisible(true);

        // stop all parsers and timers when the window closes
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                shutdownEditors();
            }
        });

        // the file-currency axis surfaces on focus: external changes show as (outdated) in the tab titles
        addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowGainedFocus(java.awt.event.WindowEvent e) {
                refreshOutdatedMarkers();
            }
        });

        // startup reopen: the most recent project of the history opens itself
        reopenLastProject();
    }

    /**
     * Opens the front entry of the project history at startup ({@code user-home/.wood/
     * projects.json}, UX layer of docs/koncepts/CONCEPT_ProjectView.md). A folder that vanished or lost its
     * project document is skipped silently - the history keeps the entry, "Open Recent" shows it
     * disabled; a dialog at startup would only state what the silent sidebar already does: no
     * project open.
     */
    private void reopenLastProject() {
        java.util.List<de.jare.tree.settings.project.HistoryEntry> projects = projectHistory.getProjects();
        if (projects.isEmpty() || projects.get(0).getProjectPath() == null) {
            return;
        }
        File last = new File(projects.get(0).getProjectPath());
        if (new de.jare.jsoncasted.project.ProjectFileService().isProjectRoot(last)) {
            getMainActions().openProject(last);
        }
    }

    private JPanel createJackUndoPanel() {
        jackPanel = new JackUndoPanel(jackmaster);
        return jackPanel;
    }

    private KIAssistantPanel kiAssistantPanel;

    private JPanel createKIAssistant() {
        return getKIAssistantPanel();
    }

    /**
     * The AI assistant bottom tab - JackMainMenu installs the thinking handler here.
     * Lazy singleton: the menu bar is built before the tab (constructor order), so the
     * handler must be installable before createKIAssistant() runs - both share one instance.
     */
    public KIAssistantPanel getKIAssistantPanel() {
        if (kiAssistantPanel == null) {
            kiAssistantPanel = new KIAssistantPanel();
        }
        return kiAssistantPanel;
    }

    private JPanel createJackClipboardPanel() {
        return jackClipboardPanel;
    }

    private JPanel createSearchResultPanel() {
        searchResultPanel = new SearchResultPanel(jackmaster);
        validationMarkerBridge = new ValidationMarkerBridge(jackmaster);
        validationMarkerBridge.setBundle(editBundle);
        validationMarkerBridge.setSourceResolver(historyEditors::get);
        validationMarkerBridge.addSearchListener(searchResultPanel);
        return searchResultPanel;
    }

    /**
     * Returns the validation marker bridge (validation results as search-result view).
     *
     * @return the bridge, or null before the search panel was created
     */
    public ValidationMarkerBridge getValidationMarkerBridge() {
        return validationMarkerBridge;
    }

    /**
     * The editors of all tabs whose tree belongs to the open bundle session (main + provider
     * trees) - the bundle search scope (concept CONCEPT_SearchScopes.md §4).
     *
     * @return the bundle tab editors, empty when no bundle is open
     */
    private List<TreeFocusComponent> bundleEditors() {
        final List<TreeFocusComponent> editors = new ArrayList<>();
        if (editBundle == null) {
            return editors;
        }
        for (final JackEditTreeContainer container : editorTrees) {
            final EditTree tree = treeOf(container);
            if (tree == null) {
                continue;
            }
            if (tree == editBundle.getMainTree()) {
                editors.add(container.getLeftTree());
                continue;
            }
            try {
                for (final String synonym : editBundle.getSortedSynonyms()) {
                    if (editBundle.findBySynonym(synonym) == tree) {
                        editors.add(container.getLeftTree());
                        break;
                    }
                }
            } catch (JsonParseException ignored) {
                // an open session has no cycle
            }
        }
        return editors;
    }

    /**
     * All JSON files of the open project (partitions walked recursively, capped) - the project
     * search scope. Reads the sidebar's project document live.
     *
     * @return the project files, empty when no project is open
     */
    private List<File> projectFiles() {
        final List<File> files = new ArrayList<>();
        final de.jare.tree.ui.project.ProjectSidebar sidebar = getProjectSidebar();
        if (sidebar == null || !sidebar.hasProject() || sidebar.getDocument() == null) {
            return files;
        }
        final File root = sidebar.getProjectRoot();
        if (root == null) {
            return files;
        }
        for (final de.jare.jsoncasted.project.Partition partition : sidebar.getDocument().getRoots()) {
            if (partition.getPath() == null) {
                continue;
            }
            final File dir = new File(root, partition.getPath());
            if (!dir.isDirectory()) {
                continue;
            }
            try (var stream = java.nio.file.Files.walk(dir.toPath())) {
                stream.filter(p -> p.toString().endsWith(".json"))
                        .map(java.nio.file.Path::toFile)
                        .forEach(files::add);
            } catch (Exception ignored) {
                // unreadable partition: skip
            }
        }
        return files;
    }

    /**
     * Finds the editor of an already-open tab by file (canonical path) - dedup for the project
     * search and navigation reuse (concept §3).
     *
     * @param file the file to look up
     * @return the tab's left editor, or null when the file is not open
     */
    private TreeFocusComponent editorForFile(File file) {
        if (file == null) {
            return null;
        }
        final String canonical;
        try {
            canonical = file.getCanonicalPath();
        } catch (IOException e) {
            return null;
        }
        for (final JackEditTreeContainer container : editorTrees) {
            final File tabFile = editorFiles.get(container);
            if (tabFile == null) {
                continue;
            }
            try {
                if (tabFile.getCanonicalPath().equals(canonical)) {
                    return container.getLeftTree();
                }
            } catch (IOException ignored) {
                // fall through
            }
        }
        return null;
    }

    /**
     * File navigation handler for project-wide search hits: reuses the open tab when the file is
     * already open (no second tab), otherwise opens it, then selects the node at the json path.
     *
     * @param file the hit's file
     * @param jsonPath the member-key path inside the file, may be null
     */
    private void openFileAndSelect(File file, List<String> jsonPath) {
        if (file == null) {
            return;
        }
        TreeFocusComponent editor = editorForFile(file);
        if (editor == null) {
            getMainActions().loadJsonFile(file);
            final JackEditTreeContainer active = getActiveContainer();
            editor = active != null ? active.getLeftTree() : null;
        }
        if (editor == null || editor.getModel() == null || jsonPath == null || jsonPath.isEmpty()) {
            return;
        }
        // resolve the member-key path in the edit tree by child names
        de.jare.jsoncasted.editor.core.EditNodeAbstract node = editor.getModel().getEditTree().getRoot();
        for (final String segment : jsonPath) {
            de.jare.jsoncasted.editor.core.EditNodeAbstract next = null;
            for (int i = 0; i < node.getChildCount(); i++) {
                final var child = node.getChildAt(i);
                if (segment.equals(child.getName())) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                return;
            }
            node = next;
        }
        final javax.swing.JTree tree = editor.getTree();
        final DefaultMutableTreeNode swingNode = editor.getModel().findNodeByIdAndRange(
                node.getEditId(), node.getLeftRange(), node.getTimesRange());
        if (swingNode == null) {
            return;
        }
        final javax.swing.tree.TreePath path = new javax.swing.tree.TreePath(swingNode.getPath());
        tree.expandPath(path);
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    private JPanel createFastLogPanel() {
        fastLogPanel = new JackFastLogPanel(jackmaster);
        return fastLogPanel;
    }

    public void openPreferences() {
        if (preferencesDialog == null) {
            preferencesDialog = new PreferencesDialog(this, settings, themeSuite, settingsService);
        }

        preferencesDialog.setVisible(true);
        preferencesDialog.toFront();
    }

    /**
     * Registers a listener that is immediately notified about the current dark mode state and
     * on every change, so toggle items stay in sync with the preferences.
     *
     * @param listener receives true when the dark mode is active
     */
    public void addDarkModeListener(Consumer<Boolean> listener) {
        darkModeListeners.add(listener);
        listener.accept(settings.isDarkMode());
    }

    public boolean isDarkMode() {
        return settings.isDarkMode();
    }

    /**
     * Switches the color mode: installs the look and feel of the target mode, refreshes all
     * windows and persists the switch, so it survives a restart.
     *
     * @param darkMode true for dark, false for light
     */
    public void setDarkMode(boolean darkMode) {
        if (settings.isDarkMode() == darkMode) {
            return;
        }
        settings.setDarkMode(darkMode);
        LafCatalog.apply(settings);
        persistSettings();
        for (Consumer<Boolean> listener : darkModeListeners) {
            listener.accept(darkMode);
        }
    }

    /**
     * Persists the wood settings, e.g. after a mode or theme switch.
     */
    public void persistSettings() {
        try {
            settingsService.saveWoodSettings(settings);
        } catch (IOException | JsonParseException | JsonWriteException ex) {
            Logger.getGlobal().log(Level.SEVERE, "Could not save wood settings: ", ex);
        }
    }

    /**
     * The user global project history ({@code user-home/.wood/projects.json}, UX layer of
     * docs/koncepts/CONCEPT_ProjectView.md): every opened or newly created project revises its front.
     *
     * @return the history, never null
     */
    public de.jare.tree.settings.project.ProjectHistory getProjectHistory() {
        return projectHistory;
    }

    /**
     * Moves a just opened or created project to the front of the history and persists the file
     * immediately - a crash never loses the last project.
     *
     * @param projectName the display name of the project
     * @param projectRoot the project root folder
     */
    public void rememberProjectInHistory(String projectName, File projectRoot) {
        if (projectName == null || projectRoot == null) {
            return;
        }
        projectHistory.remember(projectName, projectRoot.getAbsolutePath());
        try {
            settingsService.saveProjectHistory(projectHistory);
        } catch (IOException | JsonParseException | JsonWriteException ex) {
            Logger.getGlobal().log(Level.SEVERE, "Could not save the project history: ", ex);
        }
    }

    /**
     * The protection flip of an open file (concept docs/koncepts/CONCEPT_ProjectView.md, phase 20): every
     * editor tab that shows this file changes its editability at once - a fence set does not
     * wait for the next open, a removed fence releases the working view immediately. File
     * identity is the canonical path.
     *
     * @param file the file whose tabs flip
     * @param readonly true sets the fence (tabs read-only), false releases it
     */
    public void setCodeProtection(File file, boolean readonly) {
        if (file == null) {
            return;
        }
        for (JackEditTreeContainer container : editorTrees) {
            File tabFile = editorFiles.get(container);
            if (tabFile != null && sameFile(tabFile, file)) {
                container.setReadonly(readonly);
            }
        }
    }

    /**
     * Canonical file identity - the same rule as the project history: one file is one file,
     * regardless of spelling, drive case or dot segments.
     */
    private static boolean sameFile(File a, File b) {
        try {
            return a.getCanonicalFile().compareTo(b.getCanonicalFile()) == 0;
        } catch (IOException ex) {
            return a.getAbsolutePath().equalsIgnoreCase(b.getAbsolutePath());
        }
    }

    /**
     * Adds a new editor tab with the loaded JSON content.
     *
     * @param file the JSON file that was loaded
     * @param tree the Tree with the loaded content
     */
    public void addEditorTab(File file, EditTree tree) {
        addEditorTab(file, tree, null, false);
    }

    /**
     * Opens a bundle session in the editor (concept doc/JSON_BUNDLE.md, phase 4): the main file becomes the
     * editable tab identity, every sub resource of the parse bundle opens as a read only view on the SHARED
     * EditTree (visibility axis: promoted FOREGROUND, read only first - decision 3 of the plan). A previously
     * open bundle session closes; its tabs stay (their trees live on) unless a new bundle replaces them.
     *
     * @param mainFile the bundle's main resource file
     * @param bundle the session clamp with the shared trees
     */
    public void openBundle(File mainFile, EditBundle bundle) throws JsonParseException {
        openBundle(mainFile, bundle, false);
    }

    /**
     * Opens the bundle session with the main tree's editability decided by the caller. An
     * isolated source (concept docs/koncepts/CONCEPT_ProjectView.md, phase 9 - an old version to look at)
     * opens completely read-only: the main tree is a view like the provider trees, no editor
     * action writes into it.
     *
     * @param mainFile the bundle's main file (tab identity)
     * @param bundle the bundle session to open
     * @param mainReadonly true when the main tree opens as a read-only view
     * @throws JsonParseException if wiring the session fails
     */
    public void openBundle(File mainFile, EditBundle bundle, boolean mainReadonly) throws JsonParseException {
        if (editBundle != null) {
            editBundle.close();
        }
        this.editBundle = bundle;
        if (validationMarkerBridge != null) {
            validationMarkerBridge.setBundle(bundle);
        }

        addEditorTab(mainFile, bundle.getMainTree(), null, mainReadonly);
        for (final String synonym : bundle.getSortedSynonyms()) {
            final EditTree tree = bundle.findBySynonym(synonym);
            if (tree == null || tree == bundle.getMainTree()) {
                continue;
            }
            final File treeFile = resourceFileOf(tree);
            addEditorTab(treeFile, tree, "[" + synonym + "]", true);
        }
        wireChangePropagation(bundle);
        for (final JackEditTreeContainer container : editorTrees) {
            wireDependenciesController(container);
        }
    }

    /**
     * Wires the Dependencies pane mode of a tab (concept CONCEPT_ObjectPane_WoodLinks.md §11):
     * the session bundle for cross-provider link resolution plus the single-file fallback
     * opener (provider synonym → open the provider file via the retained {@code _woodProviders}
     * mapping and return its tree).
     *
     * @param container the tab's editor container
     */
    private void wireDependenciesController(JackEditTreeContainer container) {
        final DependenciesPaneController controller = container.getDependenciesController();
        if (controller == null) {
            return;
        }
        controller.setBundle(editBundle);
        controller.setTreeOpener(synonym -> openProviderTree(container, synonym));
    }

    /**
     * Resolves a provider synonym to its EditTree: from the open bundle when present, else by
     * opening the provider file named in the container's {@code _woodProviders} mapping.
     *
     * @param container the tab whose providers mapping is consulted in single-file mode
     * @param synonym the provider synonym of the link
     * @return the provider's EditTree, or null when not resolvable
     */
    private EditTree openProviderTree(JackEditTreeContainer container, String synonym) {
        if (editBundle != null) {
            return editBundle.findBySynonym(synonym);
        }
        try {
            final JackTreeModel model = container.getLeftTree().getModel();
            final EditTree tree = model != null ? model.getEditTree() : null;
            final JsonNode providers = tree != null ? tree.getProvidersNode() : null;
            if (providers == null || providers.asArray() == null) {
                return null;
            }
            for (JsonNode provider : providers.asArray()) {
                final var values = provider.asObjectValues();
                if (values == null) {
                    continue;
                }
                final JsonNode syn = values.get("synonym");
                final JsonNode filename = values.get("filename");
                if (syn != null && filename != null && synonym.equals(syn.asText())) {
                    final File file = new File(filename.asText());
                    if (file.isFile()) {
                        final JackEditTreeContainer before = getActiveContainer();
                        getMainActions().loadJsonFile(file);
                        final JackEditTreeContainer after = getActiveContainer();
                        if (after != null && after != before && after.getLeftTree().getModel() != null) {
                            return after.getLeftTree().getModel().getEditTree();
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // navigation is best effort - an unresolvable provider file just dangles
        }
        return null;
    }

    /**
     * @param tree the edit tree whose tab is asked
     * @return true when the editor showing the tree is a read-only view (isolated sources and
     * provider trees open that way)
     */
    public boolean isReadOnlyView(EditTree tree) {
        for (final JackEditTreeContainer container : editorTrees) {
            if (container.getLeftTree() != null && container.getLeftTree().getModel() != null
                    && container.getLeftTree().getModel().getEditTree() == tree) {
                return container.getLeftTree().isReadonly();
            }
        }
        return false;
    }

    /**
     * Change propagation (concept doc/JSON_BUNDLE.md): the EDITABLE session trees get a history listener - a
     * command that changes B notifies B's dependents (who references B's namespace): their tabs repaint (a
     * changed wood id or link target changes what their references mean) and the fast log records the blast
     * radius. Read only session views never edit, their histories stay silent.
     *
     * @param bundle the session to wire
     */
    private void wireChangePropagation(final EditBundle bundle) {
        for (final JackEditTreeContainer container : editorTrees) {
            final EditTree tree = container.getLeftTree() != null
                    && container.getLeftTree().getModel() != null
                            ? container.getLeftTree().getModel().getEditTree() : null;
            if (tree == null || container.getLeftTree().isReadonly()) {
                continue;
            }
            final String synonym = sessionSynonymOf(bundle, tree);
            if (synonym == null) {
                continue;
            }
            HistoryListener propagationListener = new HistoryListener() {
                        @Override
                        public void onClear(HistoryEvent event) {
                            // the propagation reacts to changes, not to clears
                        }

                        @Override
                        public void onAction(HistoryEvent event) {
                            if (HistoryEvent.ChangeType.CMD_EXECUTED.equals(event.getChangeType())
                                    || HistoryEvent.ChangeType.CMD_UNDONE.equals(event.getChangeType())
                                    || HistoryEvent.ChangeType.CMD_REDONE.equals(event.getChangeType())) {
                                propagateChangeOf(bundle, synonym);
                            }
                        }
                    };
            changePropagationListeners.add(propagationListener); // strong ref: the orator holds weak refs only
            jackmaster.getUndoManager().getManagerFor(container.getLeftTree().getModel()).getHistory()
                    .addListener(propagationListener);
        }
    }

    /**
     * Notifies the tabs of the dependents after a resource changed: repaint and a log line with the blast
     * radius (the dependent lookup itself - the full R10 dependent list - is a later stage).
     */
    private void propagateChangeOf(final EditBundle bundle, final String changedSynonym) {
        final Set<String> dependents;
        try {
            dependents = bundle.getDependents(changedSynonym);
        } catch (IllegalStateException ex) {
            return;
        }
        if (dependents == null || dependents.isEmpty()) {
            return;
        }
        for (final String dependent : dependents) {
            final EditTree dependentTree = bundle.findBySynonym(dependent);
            if (dependentTree == null) {
                continue;
            }
            final JackEditTreeContainer container = findContainerOf(dependentTree);
            if (container != null) {
                container.getLeftTree().getTree().repaint();
                container.getRightTree().getTree().repaint();
            }
        }
        jackmaster.getFastLog().tryWrite("io", "Change of '" + changedSynonym
                + "' radiates into: " + dependents);
    }

    private String sessionSynonymOf(EditBundle bundle, EditTree tree) {
        try {
            if (bundle.getMainTree() == tree) {
                return SELF_SYNONYM;
            }
            for (final String synonym : bundle.getSortedSynonyms()) {
                if (bundle.findBySynonym(synonym) == tree) {
                    return synonym;
                }
            }
        } catch (JsonParseException ex) {
            // an open session has no cycle (it opened)
        }
        return null;
    }

    /**
     * Returns the open bundle session, or null when no bundle was opened.
     *
     * @return the edit bundle of the session, or null
     */
    public EditBundle getEditBundle() {
        return editBundle;
    }

    /**
     * @return the undo manager of the window (the command funnels of the editors live here)
     */
    public JackUndoManager getUndoManager() {
        return jackmaster.getUndoManager();
    }

    /**
     * Finds the tree model that shows the given edit tree (the tab of that bundle file).
     *
     * @param tree the edit tree whose model is sought, not null
     * @return the model showing the tree, or null when no editor of this window shows it
     */
    public JackTreeModel findModelOf(EditTree tree) {
        for (final JackEditTreeContainer container : editorTrees) {
            if (container.getLeftTree() != null && container.getLeftTree().getModel() != null
                    && container.getLeftTree().getModel().getEditTree() == tree) {
                return container.getLeftTree().getModel();
            }
        }
        return null;
    }

    /**
     * Closes the open bundle session (releases the shared trees and the parse bundle). The editor tabs keep
     * their views - the session ends, the windows do what their user wants with them.
     */
    public void closeBundle() {
        if (editBundle != null) {
            editBundle.close();
            editBundle = null;
        }
    }

    private static File resourceFileOf(EditTree tree) {
        if (tree == null || tree.getOriginFile() == null) {
            return null;
        }
        return new File(tree.getOriginFile());
    }

    /**
     * Returns the edit tree shown in the left pane of the given container, or null.
     *
     * @param container the tab's editor container, may be null
     * @return its edit tree, or null
     */
    public EditTree treeOf(JackEditTreeContainer container) {
        if (container == null || container.getLeftTree() == null || container.getLeftTree().getModel() == null) {
            return null;
        }
        return container.getLeftTree().getModel().getEditTree();
    }

    /**
     * Returns the file remembered for the given editor tab, or null.
     *
     * @param container the tab's editor container, may be null
     * @return its file, or null
     */
    public File fileOf(JackEditTreeContainer container) {
        return container == null ? null : editorFiles.get(container);
    }

    /**
     * Remembers the file for the given editor tab, e.g. after a save-as from its tab popup.
     *
     * @param container the tab's editor container, not null
     * @param file the file to remember
     */
    public void setFileOf(JackEditTreeContainer container, File file) {
        editorFiles.put(container, file);
    }

    /**
     * Attaches a {@link ChangeRecorder} (change model) to the tab's history, so every executed,
     * undone and redone command is journaled (concept docs/koncepts/CONCEPT_ModelEditor.md).
     *
     * @param container the tab's editor container
     * @param file the tab's file (may be null for unsaved tabs - then no journal path exists yet)
     */
    private void attachChangeRecorder(JackEditTreeContainer container, File file) {
        try {
            final ChangeRecorder recorder = new ChangeRecorder(jackmaster.getUndoManager()
                    .getManagerFor(container.getLeftTree().getModel()).getHistory());
            changeRecorders.put(container, recorder);
            if (file != null) {
                final File journal = de.jare.jsoncasted.project.BaseSnapshotFiles.journalFor(file).toFile();
                if (journal.isFile()) {
                    jackmaster.getFastLog().tryWrite("io", "Change journal of " + file.getName() + " found ("
                            + journal.getParent() + ") - audit only, no auto replay");
                }
            }
        } catch (Exception e) {
            // the recorder is an audit aid only - never block opening a tab because of it
            jackmaster.getFastLog().tryWrite("io", "Change recorder not attached: " + e.getMessage());
        }
    }

    /**
     * Returns the change recorder of the given editor tab, or null when none is attached.
     *
     * @param container the tab's editor container, may be null
     * @return its ChangeRecorder, or null
     */
    public ChangeRecorder recorderOf(JackEditTreeContainer container) {
        return container == null ? null : changeRecorders.get(container);
    }

    /**
     * Persists the change journal of the given tab next to the saved file (sidecar in
     * {@code .wood/tmp/changes/}, same scheme as the base snapshots). Called after a successful save.
     *
     * @param container the tab whose journal is written
     * @param file the file the tab was saved to (may be null - then nothing happens)
     */
    public void persistChangeJournal(JackEditTreeContainer container, File file) {
        final ChangeRecorder recorder = recorderOf(container);
        if (recorder == null || file == null) {
            return;
        }
        try {
            recorder.writeTo(de.jare.jsoncasted.project.BaseSnapshotFiles.journalFor(file));
        } catch (Exception e) {
            jackmaster.getFastLog().tryWrite("io", "Change journal not written: " + e.getMessage());
        }
    }

    /**
     * Returns the shared instance of the main actions (save, diff) - the menu and the tab popups act on it.
     *
     * @return the main actions, created lazily
     */
    public JackMainActions getMainActions() {
        if (mainActions == null) {
            mainActions = new JackMainActions(this, jackmaster);
        }
        return mainActions;
    }

    /**
     * Returns the project sidebar (concept: docs/koncepts/CONCEPT_ProjectView.md) - the leftmost panel that
     * projects the open wood project.
     *
     * @return the sidebar of this window
     */
    public de.jare.tree.ui.project.ProjectSidebar getProjectSidebar() {
        return projectSidebar;
    }

    /**
     * Returns the editor container that shows the given edit tree in a tab, or null.
     *
     * @param tree the tree to find, may be null
     * @return its container, or null when no tab shows it
     */
    public JackEditTreeContainer tabOfTree(EditTree tree) {
        return findContainerOf(tree);
    }

    /**
     * Returns all loaded editor containers (the tab popup walks them to find a remembered side's tree).
     *
     * @return unmodifiable list of the loaded tabs
     */
    public List<JackEditTreeContainer> getAllContainers() {
        return List.copyOf(editorTrees);
    }

    /**
     * Builds the closable tab header: the title label (the OUTDATED marker updates it) and the close button.
     * Only loaded editor tabs carry it - the two fixed start tabs stay as they are.
     */
    private java.awt.Component createTabHeader(JLabel titleLabel, JackEditTreeContainer container) {
        final JPanel header = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        header.setOpaque(false);
        header.add(titleLabel);
        final JButton close = new JButton("\u2715");
        close.setFont(close.getFont().deriveFont(9f));
        close.setMargin(new java.awt.Insets(0, 4, 0, 0));
        close.setBorderPainted(false);
        close.setContentAreaFilled(false);
        close.setFocusable(false);
        close.setToolTipText("Close this tab (a tree with unsaved changes asks first)");
        close.addActionListener(e -> closeEditorTab(container));
        header.add(close);
        // the tab popup: save, save as, the disk diff and the diff pair entries of the root popup
        header.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybeShowPopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                maybeShowPopup(e);
            }

            private void maybeShowPopup(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    JackTabPopup.show(WoodWindow.this, container, header, e.getX(), e.getY());
                }
            }
        });
        return header;
    }

    /**
     * Closes one loaded editor tab (close guard, concept doc/JSON_BUNDLE.md phase 4): a tree with unsaved
     * changes asks before it goes; session trees of an open bundle are NOT closed on the EditTree level -
     * the session owns them, the tab only loses its view (promote it again any time). Plain file tabs stop
     * their parsers, exactly like the window close does.
     *
     * @param container the tab's editor container
     */
    public void closeEditorTab(JackEditTreeContainer container) {
        final EditTree tree = container.getLeftTree() != null && container.getLeftTree().getModel() != null
                ? container.getLeftTree().getModel().getEditTree() : null;
        if (tree != null && tree.isEdited()) {
            final int answer = JOptionPane.showConfirmDialog(this,
                    "This tab carries unsaved changes.\nClose it anyway (the changes are lost)?",
                    "Close tab", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.YES_OPTION) {
                return;
            }
        }
        final JScrollPane pane = containerPanes.remove(container);
        if (pane != null) {
            centerTabs.remove(pane);
        }
        editorTrees.remove(container);
        editorFiles.remove(container);
        containerTitles.remove(container);
        final ChangeRecorder recorder = changeRecorders.remove(container);
        if (recorder != null) {
            recorder.detach();
        }
        historyEditors.values().remove(container.getLeftTree());

        container.getLeftTree().stopParseRefreshTimer();
        container.getRightTree().stopParseRefreshTimer();
        if (tree != null && !isSessionTree(tree) && tree.isParserRunning()) {
            tree.stopParserService();
            tree.close();
        }
    }

    /**
     * Tells whether the tree belongs to the open bundle session - session trees stay alive after their tab
     * closes (the session owns them, they come back via promote).
     */
    private boolean isSessionTree(EditTree tree) {
        if (editBundle == null || tree == null) {
            return false;
        }
        if (editBundle.getMainTree() == tree) {
            return true;
        }
        try {
            for (final String synonym : editBundle.getSortedSynonyms()) {
                if (tree == editBundle.findBySynonym(synonym)) {
                    return true;
                }
            }
        } catch (JsonParseException ex) {
            // an open session has no cycle (it opened); safety net, never expected
        }
        return false;
    }

    /**
     * Promotes a bundle resource to its own tab again (visibility axis, concept doc/JSON_BUNDLE.md): a
     * closed session resource is BACKGROUND - this opens (or selects) its read only view.
     *
     * @param synonym the session synonym of the resource
     */
    public void showBundleResource(String synonym) {
        final EditBundle bundle = getEditBundle();
        if (bundle == null) {
            return;
        }
        final EditTree tree = bundle.findBySynonym(synonym);
        if (tree == null) {
            return;
        }
        final JackEditTreeContainer open = findContainerOf(tree);
        if (open != null) {
            final JScrollPane pane = containerPanes.get(open);
            if (pane != null) {
                centerTabs.setSelectedComponent(pane);
            }
            return;
        }
        addEditorTab(resourceFileOf(tree), tree, "[" + synonym + "]", true);
    }

    private JackEditTreeContainer findContainerOf(EditTree tree) {
        for (final JackEditTreeContainer container : editorTrees) {
            final EditTree candidate = container.getLeftTree() != null
                    && container.getLeftTree().getModel() != null
                            ? container.getLeftTree().getModel().getEditTree() : null;
            if (candidate == tree) {
                return container;
            }
        }
        return null;
    }

    /**
     * Refreshes the OUTDATED markers of all loaded tabs (concept file-currency axis made visible): a tree
     * whose origin file changed externally gets the marker in its tab title until the tab re-imports or
     * saves. Called on tab switches, window focus and after saves.
     */
    public void refreshOutdatedMarkers() {
        for (final Map.Entry<JackEditTreeContainer, String> entry : containerTitles.entrySet()) {
            final JackEditTreeContainer container = entry.getKey();
            final EditTree tree = container.getLeftTree() != null
                    && container.getLeftTree().getModel() != null
                            ? container.getLeftTree().getModel().getEditTree() : null;
            final String title = tree != null && tree.isOutdated()
                    ? entry.getValue() + "  (outdated)" : entry.getValue();
            final JScrollPane pane = containerPanes.get(container);
            if (pane == null) {
                continue;
            }
            final int index = centerTabs.indexOfComponent(pane);
            if (index >= 0) {
                // the header component carries the title label - find it and update its text
                final java.awt.Component header = centerTabs.getTabComponentAt(index);
                if (header instanceof JPanel panel) {
                    for (int i = 0; i < panel.getComponentCount(); i++) {
                        if (panel.getComponent(i) instanceof JLabel label) {
                            if (!title.equals(label.getText())) {
                                label.setText(title);
                            }
                            break;
                        }
                    }
                }
            }
        }
    }

    /**
     * Adds a new editor tab with the loaded JSON content, optionally read only and with a title hint (the
     * bundle sub resources open as read only views, concept doc/JSON_BUNDLE.md visibility axis).
     *
     * @param file the JSON file that was loaded
     * @param tree the Tree with the loaded content
     * @param titleHint extra title text after the file name, or null for none
     * @param readonly true when the tab must not edit its tree
     */
    public void addEditorTab(File file, EditTree tree, String titleHint, boolean readonly) {
        JackEditTreeContainer newContainer = new JackEditTreeContainer(
                jackmaster,
                THIS_SYNONYM,
                THIS_SYNONYM
        );
        // set the loaded EditTree in the left tree
        JackTreeModel model = new JackTreeModel(tree);
        newContainer.getLeftTree().getTree().setModel(model);
        newContainer.getLeftTree().refreshResourceInfo();
        if (readonly) {
            newContainer.getLeftTree().setReadonly(true);
            newContainer.getRightTree().setReadonly(true);
        }
        // newContainer.getLeftTree().getModel().rebuildFromDomain();

        addEditorTab(file, newContainer, titleHint);
    }

    /**
     * Wraps an editor container in its tab scroll pane. The scroll bar that scrolls the whole content (banner
     * included) is deliberately thin - about 60% of the LaF default: the trees carry their own scroll panes, the
     * outer one is only the fallback when the window is smaller than the container.
     *
     * @param container the editor container, not null.
     * @return the wrapping scroll pane with the slim scroll bars.
     */
    private JScrollPane wrapEditor(JackEditTreeContainer container) {
        final JScrollPane scrollPane = new JScrollPane(container);
        scrollPane.getVerticalScrollBar().setPreferredSize(
                new java.awt.Dimension(EDITOR_SCROLLBAR_WIDTH, 0));
        scrollPane.getHorizontalScrollBar().setPreferredSize(
                new java.awt.Dimension(0, EDITOR_SCROLLBAR_WIDTH));
        return scrollPane;
    }

    /** The slim scroll bar width of an editor tab (about 60% of the LaF default). */
    private static final int EDITOR_SCROLLBAR_WIDTH = 9;

    /**
     * Adds a new editor tab with the loaded JSON content.
     *
     * @param file the JSON file that was loaded
     * @param treeContainer the JackEditTreeContainer with the loaded content
     */
    private void addEditorTab(File file, JackEditTreeContainer treeContainer) {
        addEditorTab(file, treeContainer, null);
    }

    /**
     * Adds a new editor tab with the loaded JSON content.
     *
     * @param file the JSON file that was loaded
     * @param treeContainer the JackEditTreeContainer with the loaded content
     * @param titleHint extra title text after the file name, or null for none
     */
    private void addEditorTab(File file, JackEditTreeContainer treeContainer, String titleHint) {
        editorTrees.add(treeContainer);
        editorFiles.put(treeContainer, file);
        attachChangeRecorder(treeContainer, file);
        wireDependenciesController(treeContainer);
        if (validationMarkerBridge != null) {
            // revalidate the tab's tree after each executed/undone/redone command (debounced in the
            // bridge); the history->editor map lets the bridge resolve the edited tab from the event
            final HistoryManager history = jackmaster.getUndoManager()
                    .getManagerFor(treeContainer.getLeftTree().getModel()).getHistory();
            history.addListener(validationMarkerBridge);
            historyEditors.put(history, treeContainer.getLeftTree());
        }
        String tabTitle = file != null ? file.getName() : "New Editor";
        if (titleHint != null && !titleHint.isBlank()) {
            tabTitle = tabTitle + "  " + titleHint;
        }
        JScrollPane scrollPane = wrapEditor(treeContainer);
        centerTabs.addTab(tabTitle, scrollPane);
        centerTabs.setSelectedComponent(scrollPane);

        // the closable header (the tab title lives here - the OUTDATED marker updates this label too)
        containerPanes.put(treeContainer, scrollPane);
        containerTitles.put(treeContainer, tabTitle);
        final JLabel titleLabel = new JLabel(tabTitle);
        centerTabs.setTabComponentAt(centerTabs.getTabCount() - 1,
                createTabHeader(titleLabel, treeContainer));

        // Add popup to the new tree
        JackEditPopup jackPopup = new JackEditPopup(jackmaster);
        JackEditPopup.installOn(treeContainer.getLeftTree().getTree(), jackPopup);
        JackEditPopup.installOn(treeContainer.getRightTree().getTree(), jackPopup);

        // Set initial active editor
        jackmaster.setActiveEditor(treeContainer.getLeftTree(), this);
    }

    /**
     * Returns the editor container of the currently active editor tab, or { null} when no loaded editor
     * is active. The fixed empty start editors are not part of the loaded editor list.
     *
     * @return the active JackEditTreeContainer, or { null}
     */
    public JackEditTreeContainer getActiveContainer() {
        final Object active = jackmaster.getActiveEditor();
        if (!(active instanceof JackEditTree)) {
            return null;
        }
        for (JackEditTreeContainer container : editorTrees) {
            if (container.getLeftTree() == active || container.getRightTree() == active) {
                return container;
            }
        }
        return null;
    }

    /**
     * Returns the edit tree of the loaded file of the currently active editor tab. The file content lives in the
     * left tree of its container, regardless of which side has the focus.
     *
     * @return the edit tree of the active editor tab, or { null}
     */
    public EditTree getActiveEditTree() {
        final JackEditTreeContainer container = getActiveContainer();
        if (container == null || container.getLeftTree() == null || container.getLeftTree().getModel() == null) {
            return null;
        }
        return container.getLeftTree().getModel().getEditTree();
    }

    /**
     * Returns the file of the currently active editor tab, or { null} when the tree was not loaded from a
     * file and has not been saved yet.
     *
     * @return the file of the active editor tab, or { null}
     */
    public File getActiveFile() {
        final JackEditTreeContainer container = getActiveContainer();
        return container == null ? null : editorFiles.get(container);
    }

    /**
     * Sets the file of the currently active editor tab, e.g. after a save-as.
     *
     * @param file the file to remember for the active editor tab
     */
    public void setActiveFile(File file) {
        final JackEditTreeContainer container = getActiveContainer();
        if (container != null) {
            editorFiles.put(container, file);
        }
    }

    /**
     * Stops all parse refresh timers and parser services for all editor tabs.
     * Called when the window is closing.
     */
    private void shutdownEditors() {
        for (JackEditTreeContainer container : editorTrees) {
            container.getLeftTree().stopParseRefreshTimer();
            container.getRightTree().stopParseRefreshTimer();
            EditTree leftTree = container.getLeftTree().getModel().getEditTree();
            if (leftTree != null && leftTree.isParserRunning()) {
                leftTree.stopParserService();
                leftTree.close();
            }
        }
        // the bundle session ends with the window - the clamp releases the shared trees
        closeBundle();
    }

    /**
     * Shows an error dialog with the given message.
     *
     * @param message the error message to display
     */
    public void showErrorDialog(String message) {
        JOptionPane.showMessageDialog(this,
                message,
                "Error",
                JOptionPane.ERROR_MESSAGE);
    }

}
