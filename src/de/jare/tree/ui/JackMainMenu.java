/* <copyright>
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.clipboard.ClipboardManager;
import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.ParseMode;
import de.jare.jsoncasted.io.JsonParseException;
import de.jare.tree.control.JackMasterControl;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_ANNOTATION;
import static de.jare.tree.control.listeners.ContentListener.EDIT_ADD_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_COPY;
import static de.jare.tree.control.listeners.ContentListener.EDIT_CUT;
import static de.jare.tree.control.listeners.ContentListener.EDIT_DELETE_NODE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE;
import static de.jare.tree.control.listeners.ContentListener.EDIT_PASTE_UNDERNEATH;
import static de.jare.tree.control.listeners.ContentListener.EDIT_RENAME_NODE;
import de.jare.tree.control.listeners.ParseModeListener;
import de.jare.tree.control.listeners.TreeFocusComponent;
import de.jare.tree.control.listeners.TreeFocusListener;
import java.awt.event.KeyEvent;
import java.io.File;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.tree.DefaultMutableTreeNode;

public class JackMainMenu extends JMenuBar {

    private final WoodWindow woodWindow;
    private final JackMasterControl master;
    private final JackMainActions mainActions;
    private final JMenuItem pasteItem;
    private final JMenuItem pasteUnderneathItem;
    private final JMenuItem deleteNodeItem;
    private final JMenuItem cutItem;
    private final JMenu addNodeMenu;
    private final JMenu addAnnotationMenu;
    private final JMenuItem addNodeItem;
    private final JMenuItem addAnnotationItem;
    private final JMenuItem renameNodeItem;
    private boolean lastRootSelected;
    private Object lastSelectedNode;
    private TreeFocusComponent lastSelectedEditor;
    // The orator of the master control holds its listeners via weak references
    // only: the fields keep the listeners reachable, otherwise the garbage
    // collector silently deregisters them and the menu state freezes.
    private final TreeFocusListener selectionListener;
    private final ClipboardManager.ClipboardChangeListener clipboardListener;
    private final ParseModeListener parseModeListener;

    public JackMainMenu(WoodWindow mainFrame, JackMasterControl master) {
        this.woodWindow = mainFrame;
        this.master = master;
        this.mainActions = mainFrame.getMainActions();

        // File menu: single file actions without bundle or project state
        JMenu fileMenu = new JMenu("File");
        fileMenu.setMnemonic(KeyEvent.VK_F);

        JMenuItem openItem = new JMenuItem("Open...", UiIcons.openFileIcon());
        JMenuItem saveItem = new JMenuItem("Save", UiIcons.saveIcon());
        JMenuItem saveAsItem = new JMenuItem("Save As...", UiIcons.saveIcon());
        JMenuItem diffChangesItem = new JMenuItem("Diff Changes (vs. Disk)");
        JMenuItem exitItem = new JMenuItem("Exit");

        exitItem.addActionListener(e -> woodWindow.dispose());
        openItem.addActionListener(e -> openJsonFile());
        saveItem.addActionListener(e -> mainActions.saveActiveFile());
        saveAsItem.addActionListener(e -> mainActions.saveActiveFileAs());
        diffChangesItem.addActionListener(e -> mainActions.diffActiveAgainstDisk("menu diff changes"));

        fileMenu.add(openItem);
        fileMenu.add(saveItem);
        fileMenu.add(saveAsItem);
        fileMenu.add(diffChangesItem);
        fileMenu.addSeparator();
        fileMenu.add(exitItem);

        // Bundle menu: the multi resource session (concepts docs/concepts/json-bundle.md (jsonCasted) and docs/concepts/tree-diff.md (jsonCasted))
        JMenu bundleMenu = new JMenu("Bundle");
        bundleMenu.setMnemonic(KeyEvent.VK_B);

        JMenuItem openBundleItem = new JMenuItem("Open Bundle...", UiIcons.openBundleIcon());
        JMenuItem closeBundleItem = new JMenuItem("Close Bundle");
        JMenuItem showResourceItem = new JMenuItem("Show Bundle Resource...");
        JMenuItem duplicateBundleItem = new JMenuItem("Duplicate Bundle...");
        JMenuItem renameItemItem = new JMenuItem("Rename Bundle Item...");
        JMenuItem generateItem = new JMenuItem("Generate from Active Bundle...");
        JMenuItem copyAsPathItem = new JMenuItem("Copy as Path");
        JMenuItem showInExplorerItem = new JMenuItem("Show in Explorer");

        openBundleItem.addActionListener(e -> openJsonBundle());
        closeBundleItem.addActionListener(e -> woodWindow.closeBundle());
        showResourceItem.addActionListener(e -> showBundleResource());
        duplicateBundleItem.addActionListener(e -> mainActions.duplicateActiveBundle());
        renameItemItem.addActionListener(e -> mainActions.renameBundleItem());
        generateItem.addActionListener(e -> mainActions.generateActiveBundle());
        copyAsPathItem.addActionListener(e -> mainActions.copyBundleAsPath());
        showInExplorerItem.addActionListener(e -> mainActions.showBundleInExplorer());

        bundleMenu.add(openBundleItem);
        bundleMenu.add(closeBundleItem);
        bundleMenu.add(showResourceItem);
        bundleMenu.add(duplicateBundleItem);
        bundleMenu.add(renameItemItem);
        bundleMenu.add(generateItem);
        bundleMenu.addSeparator();
        bundleMenu.add(copyAsPathItem);
        bundleMenu.add(showInExplorerItem);

        // Project menu: the .wood/project.json scope (concept docs/concepts/project-view.md, sections 1 and 8)
        JMenu projectMenu = new JMenu("Project");
        projectMenu.setMnemonic(KeyEvent.VK_P);

        JMenuItem newProjectItem = new JMenuItem("New Project...", UiIcons.newProjectIcon());
        JMenuItem openProjectItem = new JMenuItem("Open Project...", UiIcons.openProjectIcon());
        JMenuItem closeProjectItem = new JMenuItem("Close Project");
        JMenuItem refreshProjectItem = new JMenuItem("Refresh", UiIcons.refreshIcon());
        // the recent list is rebuilt at select time - it moves with every open/create
        JMenu recentProjectsMenu = new JMenu("Open Recent");
        recentProjectsMenu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override
            public void menuSelected(javax.swing.event.MenuEvent e) {
                rebuildRecentProjects(recentProjectsMenu);
            }

            @Override
            public void menuDeselected(javax.swing.event.MenuEvent e) {
                // nothing to do
            }

            @Override
            public void menuCanceled(javax.swing.event.MenuEvent e) {
                // nothing to do
            }
        });

        newProjectItem.addActionListener(e -> mainActions.newProject());
        openProjectItem.addActionListener(e -> mainActions.chooseAndOpenProject());
        closeProjectItem.addActionListener(e -> woodWindow.getProjectSidebar().closeProject());
        refreshProjectItem.addActionListener(e -> woodWindow.getProjectSidebar().refreshProject());

        projectMenu.add(newProjectItem);
        projectMenu.add(openProjectItem);
        projectMenu.add(recentProjectsMenu);
        projectMenu.addSeparator();

        // Add Folder: the partition roles of the concept (section 2) and the bundle folder -
        // every entry asks for the name, the folder on disk and the project document grow together
        JMenu addFolderMenu = new JMenu("Add Folder");
        addFolderMenu.setIcon(UiIcons.newProjectIcon());
        for (de.jare.jsoncasted.project.PartitionType type : de.jare.jsoncasted.project.PartitionType.VALUES) {
            if (type == de.jare.jsoncasted.project.PartitionType.ISOLATED) {
                continue; // an isolated mount is an old world from outside, never created empty
            }
            JMenuItem typeItem = new JMenuItem(type.getName());
            typeItem.addActionListener(e -> mainActions.addProjectFolder(type));
            addFolderMenu.add(typeItem);
        }
        JMenuItem bundleFolderItem = new JMenuItem("bundle");
        bundleFolderItem.addActionListener(e -> mainActions.addProjectBundle());
        addFolderMenu.addSeparator();
        addFolderMenu.add(bundleFolderItem);
        projectMenu.add(addFolderMenu);

        projectMenu.addSeparator();
        projectMenu.add(closeProjectItem);
        projectMenu.add(refreshProjectItem);

        // Edit menu: clipboard operations first, then the structural node operations
        // (items from the shared factory - the popup builds the same items via EditMenuItems)
        JMenuItem copyItem = EditMenuItems.copy(master, this);
        cutItem = EditMenuItems.cut(master, this);
        pasteItem = EditMenuItems.paste(master, this);
        pasteUnderneathItem = EditMenuItems.pasteUnderneath(master, this);

        JMenu editMenu = new JMenu("Edit");
        editMenu.setMnemonic(KeyEvent.VK_E);

        editMenu.add(copyItem);
        editMenu.add(cutItem);
        editMenu.add(pasteItem);
        editMenu.add(pasteUnderneathItem);
        editMenu.addSeparator();

        addNodeMenu = new JMenu("Add Node");
        addAnnotationMenu = new JMenu("Add Annotation");
        deleteNodeItem = EditMenuItems.deleteNode(master, this);
        renameNodeItem = EditMenuItems.renameNode(master, this);

        addNodeItem = EditMenuItems.addNode(master, this);
        addAnnotationItem = EditMenuItems.addAnnotation(master, this);

        editMenu.add(addNodeItem);
        editMenu.add(addNodeMenu);
        editMenu.add(addAnnotationItem);
        editMenu.add(addAnnotationMenu);
        editMenu.add(deleteNodeItem);
        editMenu.add(renameNodeItem);
        editMenu.addSeparator();

        JMenuItem reparseItem = new JMenuItem("Re-parse Types");
        reparseItem.addActionListener(e -> triggerReparse());
        editMenu.add(reparseItem);

        JMenu optionsMenu = new JMenu("Options");
        JMenuItem preferencesItem = new JMenuItem("Preferences");
        JCheckBoxMenuItem darkModeItem = new JCheckBoxMenuItem("Dark Mode");

        preferencesItem.addActionListener(e -> openPreferences());
        darkModeItem.addActionListener(e -> woodWindow.setDarkMode(darkModeItem.isSelected()));
        woodWindow.addDarkModeListener(darkModeItem::setSelected);

        optionsMenu.add(preferencesItem);
        optionsMenu.addSeparator();
        optionsMenu.add(darkModeItem);

        // Info menu
        JMenu infoMenu = new JMenu("Info");
        infoMenu.setMnemonic(KeyEvent.VK_I);

        JMenuItem aboutItem = new JMenuItem("About...");
        aboutItem.addActionListener(e
                -> JOptionPane.showMessageDialog(woodWindow,
                        "Tree Editor\n© 2026",
                        "About",
                        JOptionPane.INFORMATION_MESSAGE
                )
        );
        infoMenu.add(aboutItem);

        // Harness menu: the agent entry points (harness.md §3, §15) - run a task
        // against the current project, show the live task tree of the last run
        JMenu harnessMenu = new JMenu("Harness");
        harnessMenu.setMnemonic(KeyEvent.VK_H);
        JMenuItem runTaskItem = new JMenuItem("Run Task...");
        JMenuItem runSelectionItem = new JMenuItem("Run Task from Selection...");
        JMenuItem showHarnessItem = new JMenuItem("Show Harness Window");
        de.jare.tree.ui.harness.HarnessController harnessController =
                new de.jare.tree.ui.harness.HarnessController(woodWindow);
        runTaskItem.addActionListener(e -> harnessController.runTaskInteractive(
                woodWindow.getProjectSidebar().getProjectRoot()));
        // §3 entry point 2: the editor selection is turned into a prompt and continued here
        runSelectionItem.addActionListener(e -> harnessController.runTaskFromSelection(
                woodWindow.getProjectSidebar().getProjectRoot(),
                lastSelectedNode == null ? "" : String.valueOf(lastSelectedNode)));
        showHarnessItem.addActionListener(e -> harnessController.showView());
        // KI pane (Enter / "Ask AI") -> main harness control instance -> AskAi run with the prompt
        if (woodWindow.getKIAssistantPanel() != null) {
            // §17: /cmd replies (ChatCommandService via HarnessController) land in the output area
            harnessController.setCommandReplyHandler(woodWindow.getKIAssistantPanel()::appendOutput);
            // §18 orators: the KI pane subscribes on the memory objects (CommandHistory /
            // WorkResponse of every run's MemoryQuest) - the controller holds no UI reference
            // and no project root is needed here (the sidebar does not exist yet in this
            // constructor; the controller attaches pending listeners when the service is
            // created). The pane holds its listeners as fields (orators are weak, §18.6).
            // Loop actions render as gray lines (60% fg + 40% bg) live during the run, the
            // final answer in normal color when the run ends.
            woodWindow.getKIAssistantPanel().installHarnessOrators();
            harnessController.addCommandListener(woodWindow.getKIAssistantPanel().commandListener);
            harnessController.addResponseListener(woodWindow.getKIAssistantPanel().responseListener);
            woodWindow.getKIAssistantPanel().setThinkingHandler(prompt -> harnessController.runAskAi(
                    woodWindow.getProjectSidebar().getProjectRoot(), prompt));
        }
        harnessMenu.add(runTaskItem);
        harnessMenu.add(runSelectionItem);
        harnessMenu.add(showHarnessItem);

        add(fileMenu);
        add(bundleMenu);
        add(projectMenu);
        add(harnessMenu);
        add(editMenu);
        add(optionsMenu);
        add(infoMenu);

        selectionListener = new TreeFocusListener() {
            @Override
            public void onNodeSelected(DefaultMutableTreeNode node, Object trigger, boolean rootSelected) {
                lastSelectedNode = node;
                lastRootSelected = rootSelected;
                if (trigger instanceof TreeFocusComponent treeFocusComponent) {
                    lastSelectedEditor = treeFocusComponent;
                }
                updateMenuEnabledState(rootSelected, node instanceof DefaultMutableTreeNode);
            }

            @Override
            public void onEditorSelected(TreeFocusComponent editor, Object trigger) {
                lastSelectedEditor = editor;
                updateMenuEnabledState(false, true);
            }
        };
        master.addSelectionListener(7, selectionListener);

        clipboardListener = stashName -> updatePasteEnabled();
        master.getClipboardManager().addClipboardChangeListener(9, clipboardListener);

        // The parse mode may change without a selection change (mode combo): rebuild the menus when it does.
        parseModeListener = (source, newMode)
                -> updateMenuEnabledState(lastRootSelected, lastSelectedNode instanceof DefaultMutableTreeNode);
        master.addParseModeListener(6, parseModeListener);

    }

    private void updateMenuEnabledState(boolean rootSelected, boolean nodeExists) {
        boolean isReadonly = lastSelectedEditor == null || lastSelectedEditor.isReadonly();
        boolean enableCutDelete = !isReadonly && !rootSelected && nodeExists;
        boolean enableAddRename = !isReadonly && nodeExists;

        final EditTree editTree = activeEditTree();
        final EditNodeAbstract selected = selectedData();
        final boolean hard = editTree != null && editTree.getParseMode() == ParseMode.HARD_PARSE
                && editTree.getJsonModelDescriptor() != null;
        HardEditMenuBuilder.populateAddNodeMenu(addNodeMenu, master, editTree, selected);
        HardEditMenuBuilder.populateAddAnnotationMenu(addAnnotationMenu, master, editTree, selected);

        deleteNodeItem.setEnabled(enableCutDelete);
        cutItem.setEnabled(enableCutDelete);
        renameNodeItem.setEnabled(enableAddRename);
        // Soft mode offers the generic adds directly, hard mode only the permissible types as sub menu.
        HardEditMenuBuilder.switchModeItems(addNodeItem, addNodeMenu, hard);
        HardEditMenuBuilder.switchModeItems(addAnnotationItem, addAnnotationMenu, hard);
        final boolean parentAnnotation = canParentAnnotation();
        addNodeItem.setEnabled(enableAddRename);
        addAnnotationItem.setEnabled(enableAddRename && parentAnnotation);
        addNodeMenu.setEnabled(enableAddRename && (!hard || HardEditMenuBuilder.hasAddNodeProposals(editTree, selected)));
        addAnnotationMenu.setEnabled(enableAddRename && parentAnnotation
                && (!hard || HardEditMenuBuilder.hasAddAnnotationProposals(editTree, selected)));

        EditMenuEnablementLogger.logAddMenus(master, "main menu", hard, isReadonly, nodeExists,
                enableAddRename, parentAnnotation, editTree, selected);

        updatePasteEnabled();
    }

    /**
     * Checks whether the last selected node can parent an annotation (owning object or field property).
     *
     * @return true when an annotation may be added to the selection
     */
    private boolean canParentAnnotation() {
        final EditNodeAbstract selected = selectedData();
        return selected != null && selected.canBeParentOfAnnotation();
    }

    /**
     * Returns the edit data of the last selected node.
     *
     * @return the selected EditNodeAbstract, or null
     */
    private EditNodeAbstract selectedData() {
        if (lastSelectedNode instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof EditNodeAbstract data) {
            return data;
        }
        return null;
    }

    /**
     * Returns the edit tree of the last selected editor.
     *
     * @return the EditTree of the selection, or null
     */
    private EditTree activeEditTree() {
        return lastSelectedEditor instanceof JackEditTree editTree
                ? editTree.getModel().getEditTree() : null;
    }

    private void updatePasteEnabled() {
        boolean isReadonly = lastSelectedEditor != null && lastSelectedEditor.isReadonly();
        if (isReadonly) {
            pasteItem.setEnabled(false);
            pasteUnderneathItem.setEnabled(false);
            return;
        }

        boolean canPaste = false;
        boolean canPasteUnderneath = false;
        if (lastSelectedNode instanceof DefaultMutableTreeNode dmtn) {
            Object uo = dmtn.getUserObject();
            if (uo instanceof EditNode targetData) {
                canPaste = master.getClipboardManager().canPasteTo(targetData);
            }
            // For paste underneath, check if parent exists and can accept paste
            DefaultMutableTreeNode parent = (DefaultMutableTreeNode) dmtn.getParent();
            if (parent != null) {
                Object parentUo = parent.getUserObject();
                if (parentUo instanceof EditNode parentData) {
                    canPasteUnderneath = master.getClipboardManager().canPasteTo(parentData);
                }
            }
        }
        pasteItem.setEnabled(canPaste);
        pasteUnderneathItem.setEnabled(canPasteUnderneath);
    }

    private void openPreferences() {
        woodWindow.openPreferences();
    }

    /**
     * Rebuilds the "Open Recent" sub menu from the project history ({@code user-home/.wood/
     * projects.json}). Every entry opens its project directly; an entry whose folder no longer
     * carries a project document stays visible (the path is the clue) but disabled.
     *
     * @param recentProjectsMenu the sub menu to fill
     */
    private void rebuildRecentProjects(JMenu recentProjectsMenu) {
        recentProjectsMenu.removeAll();
        java.util.List<de.jare.tree.settings.project.HistoryEntry> projects
                = woodWindow.getProjectHistory().getProjects();
        if (projects.isEmpty()) {
            JMenuItem none = new JMenuItem("(no projects yet)");
            none.setEnabled(false);
            recentProjectsMenu.add(none);
            return;
        }
        de.jare.jsoncasted.project.ProjectFileService projectService
                = new de.jare.jsoncasted.project.ProjectFileService();
        for (de.jare.tree.settings.project.HistoryEntry entry : projects) {
            if (entry == null || entry.getProjectPath() == null) {
                continue;
            }
            java.io.File folder = new java.io.File(entry.getProjectPath());
            String label = entry.getProjectName() != null && !entry.getProjectName().isBlank()
                    ? entry.getProjectName() : folder.getName();
            JMenuItem item = new JMenuItem(label, UiIcons.openProjectIcon());
            item.setToolTipText(entry.getProjectPath());
            if (folder.isDirectory() && projectService.isProjectRoot(folder)) {
                item.addActionListener(e -> mainActions.openProject(folder));
            } else {
                item.setEnabled(false);
            }
            recentProjectsMenu.add(item);
        }
    }

    private void triggerReparse() {
        if (lastSelectedEditor instanceof JackEditTree editTree) {
            EditTree tree = editTree.getModel().getEditTree();
            if (tree != null && tree.isParserRunning()) {
                tree.triggerFullReparse();
                JOptionPane.showMessageDialog(woodWindow,
                        "Re-parsing started. Watch the tree view for the status.",
                        "Re-parse",
                        JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(woodWindow,
                        "No active parser for this editor.",
                        "Re-parse",
                        JOptionPane.WARNING_MESSAGE);
            }
        }
    }

    private void openJsonFile() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileFilter(new FileNameExtensionFilter("JSON Files", "json"));
        fileChooser.setDialogTitle("Open JSON file");

        int result = fileChooser.showOpenDialog(woodWindow);
        if (result == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            mainActions.loadJsonFile(selectedFile);
        }
    }

    /**
     * Promotes a bundle resource to its own tab (visibility axis, concept docs/concepts/json-bundle.md (jsonCasted)): a closed
     * session resource is BACKGROUND - this opens (or selects) its read only view.
     */
    private void showBundleResource() {
        final de.jare.jsoncasted.editor.core.EditBundle bundle = woodWindow.getEditBundle();
        if (bundle == null) {
            JOptionPane.showMessageDialog(woodWindow,
                    "No bundle session is open (Bundle > Open Bundle... first).",
                    "Show Bundle Resource", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            final String[] synonyms = bundle.getSortedSynonyms().toArray(new String[0]);
            final Object chosen = JOptionPane.showInputDialog(woodWindow, "Bundle resource:",
                    "Show Bundle Resource", JOptionPane.PLAIN_MESSAGE, null, synonyms, synonyms[0]);
            if (chosen instanceof String synonym) {
                woodWindow.showBundleResource(synonym);
            }
        } catch (de.jare.jsoncasted.io.JsonParseException ex) {
            woodWindow.showErrorDialog("Bundle graph error: " + ex.getMessage());
        }
    }

    /**
     * Opens a bundle session: the chosen file is the bundle's main resource; every provider file of its graph
     * shares the ONE session (concept docs/concepts/json-bundle.md (jsonCasted)).
     */
    private void openJsonBundle() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileFilter(new FileNameExtensionFilter("JSON Files", "json"));
        fileChooser.setDialogTitle("Open bundle (main resource file)");

        int result = fileChooser.showOpenDialog(woodWindow);
        if (result == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            mainActions.loadJsonBundle(selectedFile);
        }
    }

}
