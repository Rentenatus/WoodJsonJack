/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.BundleDuplicator;
import de.jare.jsoncasted.editor.core.BundleRenamer;
import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.EditTreeWriter;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.editor.core.SaveGuard;
import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.io.JsonParseException;
import de.jare.jsoncasted.io.JsonWriteException;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.jsoncasted.lang.JsonResource;
import de.jare.jsoncasted.project.Partition;
import de.jare.jsoncasted.project.PartitionType;
import de.jare.jsoncasted.project.ProjectDocument;
import de.jare.jsoncasted.project.ProjectFileService;
import de.jare.tree.control.JackMasterControl;
import de.jare.tree.ui.project.GeneratorRunAction;
import de.jare.tree.ui.project.ProjectBundleResolver;
import de.jare.tree.control.model.JackTreeModel;
import de.jare.tree.ui.project.ProjectTreeNode;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Facade for the main window's file-level actions: loading JSON files and bundles (with description
 * files and path shift tolerance), the tree diff against disk and the description file chooser. The
 * project/bundle structure actions live in {@link ProjectStructureActions}, the save/save-as actions
 * in {@link SaveFileActions} - this class only delegates, so the public API stays unchanged.
 *
 * @author Janusch Rentenatus
 */
public class JackMainActions {

    private final WoodWindow woodWindow;
    private final JackMasterControl master;

    public JackMainActions(WoodWindow woodWindow, JackMasterControl master) {
        this.woodWindow = woodWindow;
        this.master = master;
    }


    private ProjectStructureActions projectActions;
    private SaveFileActions saveActions;

    private ProjectStructureActions projectActions() {
        if (projectActions == null) {
            projectActions = new ProjectStructureActions(woodWindow, master);
        }
        return projectActions;
    }

    private SaveFileActions saveActions() {
        if (saveActions == null) {
            saveActions = new SaveFileActions(woodWindow, master, this);
        }
        return saveActions;
    }


    /**
     * Loads a JSON file and its associated description files if present.
     *
     * @param file the JSON file to load
     */
    public void loadJsonFile(File file) {
        // an already open file is not re-parsed into a second tree silently: the explicit open
        // warns that the new copy is ISOLATED - it does not participate in the bundle import
        // wiring (concept project-imports.md); the double-click path selects the open tab
        // instead (WoodWindow.selectOpenTab)
        final boolean alreadyOpen = woodWindow.findContainerByFile(file) != null;
        if (alreadyOpen) {
            woodWindow.showWarningDialog("The file is already open: " + file.getName() + "\n\n"
                    + "This opens an ISOLATED copy - a separate read-only view that does not\n"
                    + "participate in the bundle import wiring. Work on the existing tab instead.");
        }
        try {
            // 1. Load main file
            EditTree tree = JsonTreeConverter.fromJsonFile(file);
            if (tree == null) {
                return;
            }
            EditNode rootNode = tree.getRoot();
            if (rootNode == null) {
                return;
            }
            final String descriptionFilePath = tree.getDescriptionFilePath();
            if (descriptionFilePath != null && tree.getJsonModelDescriptor() == null) {
                File descrFile = new File(descriptionFilePath);

                if (!descrFile.exists()) {
                    descrFile = choseDescriptionFile(descriptionFilePath, file.getName());
                }
                if (descrFile != null && descrFile.exists()) {
                    JsonTreeConverter.loadDescrAndConvertRessourceToEditTree(tree, descrFile.getCanonicalPath(), descrFile);
                }
            }
            woodWindow.addEditorTab(file, tree, null, alreadyOpen);
            master.getFastLog().tryWrite("io", "Loaded " + file.getName()
                    + (alreadyOpen ? " (isolated copy - not part of the import wiring)" : ""));
        } catch (IOException | JsonParseException e) {
            master.getFastLog().tryWrite("io", "Load failed: " + file.getName() + " - " + e.getMessage());
            woodWindow.showErrorDialog("Error opening file: " + e.getMessage());
        }
    }

    /**
     * Opens a bundle session (concept docs/concepts/json-bundle.md (jsonCasted), phase 4): ONE parse bundle load, every resource
     * converted exactly once, the main file as editable tab, the sub resources as read only views on the shared
     * trees - B exists once, every tab sees the same EditTree.
     *
     * @param file the bundle's main resource file
     */
    public void loadJsonBundle(File file) {
        loadJsonBundle(file, false);
    }

    /**
     * Opens a bundle session with the main tree's editability decided by the caller: an
     * ISOLATED source (concept docs/concepts/project-view.md, phase 9 - an old version to look at)
     * opens completely read-only, no editor action writes into it.
     *
     * @param file the bundle's main resource file
     * @param mainReadonly true when the main tree opens as a read-only view
     */
    public void loadJsonBundle(File file, boolean mainReadonly) {
        // an already open file is not re-opened into a second session silently: the explicit open
        // warns that the new copy is ISOLATED - legacy lane without the project's BundleResolver,
        // so it does not participate in the import wiring (concept project-imports.md);
        // the double-click path selects the open tab instead (WoodWindow.selectOpenTab)
        final boolean alreadyOpen = woodWindow.findContainerByFile(file) != null;
        if (alreadyOpen) {
            woodWindow.showWarningDialog("The file is already open: " + file.getName() + "\n\n"
                    + "This opens an ISOLATED copy - a separate read-only session that does not\n"
                    + "participate in the bundle import wiring. Work on the existing tab instead.");
        }
        try {
            // with an open project the descriptor imports are wired (concept
            // docs/concepts/project-imports.md): the bundle resolves its imports through the
            // project's BundleResolver - cross-bundle links work, unresolved imports stay soft
            // warnings. Without an open project - and for an isolated second copy - the legacy lane
            // opens, byte-identical.
            final File projectRoot = alreadyOpen ? null : woodWindow.getProjectRoot();
            final EditBundle bundle = projectRoot != null
                    ? EditBundle.open(file, new ProjectBundleResolver(projectRoot))
                    : EditBundle.open(file);
            for (String warning : bundle.getWarnings()) {
                master.getFastLog().tryWrite("import", "Bundle import: " + warning);
            }
            woodWindow.openBundle(file, bundle, mainReadonly || alreadyOpen);
            master.getFastLog().tryWrite("io", "Loaded bundle " + file.getName()
                    + " (" + bundle.getSortedSynonyms().size() + " resources"
                    + (mainReadonly ? ", read-only view" : "") + ")");
        } catch (IOException | JsonParseException e) {
            master.getFastLog().tryWrite("io", "Bundle load failed: " + file.getName() + " - " + e.getMessage());
            woodWindow.showErrorDialog("Error opening bundle: " + e.getMessage());
        }
    }

    /**
     * Opens a file as an ISOLATED view (concept project-imports.md §9/§10): the legacy
     * lane WITHOUT the project's BundleResolver, read-only - a frozen stand (BAK, git commit,
     * deliberate second copy) never participates in the import wiring. Used for the BAK stands
     * of {@code BundleBakStore}.
     *
     * @param file the bundle's main resource file of the isolated stand
     */
    public void loadJsonBundleIsolated(File file) {
        try {
            final EditBundle bundle = EditBundle.open(file);
            for (String warning : bundle.getWarnings()) {
                master.getFastLog().tryWrite("import", "Bundle import: " + warning);
            }
            woodWindow.openBundle(file, bundle, true);
            master.getFastLog().tryWrite("io", "Loaded ISOLATED view " + file.getName()
                    + " (" + bundle.getSortedSynonyms().size() + " resources, read-only,"
                    + " not part of the import wiring)");
        } catch (IOException | JsonParseException e) {
            master.getFastLog().tryWrite("io", "Isolated load failed: " + file.getName() + " - " + e.getMessage());
            woodWindow.showErrorDialog("Error opening isolated view: " + e.getMessage());
        }
    }

    /**
     * Duplicates the currently open bundle session (feature: bundle duplicate): the dialog lists the bundle
     * main and all resources with copy checkbox, old name, editable new name and new full path; on
     * "Duplicate" the files are copied with all references rewritten ({@link BundleDuplicator#duplicate})
     * and the new bundle opens as the session.
     */
    public void duplicateActiveBundle() {
        final EditBundle bundle = woodWindow.getEditBundle();
        if (bundle == null) {
            woodWindow.showErrorDialog("No bundle is open - open a bundle first,\n"
                    + "or right-click a bundle in the project sidebar.");
            return;
        }
        final List<BundleDuplicator.Entry> entries;
        try {
            entries = BundleDuplicateDialog.showDialog(woodWindow, BundleDuplicator.plan(bundle));
        } catch (JsonParseException e) {
            woodWindow.showErrorDialog("Cannot read the bundle: " + e.getMessage());
            return;
        }
        if (entries == null) {
            return; // cancelled
        }
        try {
            final EditBundle copy = BundleDuplicator.duplicate(bundle, entries);
            final BundleDuplicator.Entry mainEntry = BundleDuplicateDialog.mainEntryOf(entries);
            final File mainFile = new File(mainEntry.newPath());
            woodWindow.openBundle(mainFile, copy, false);
            master.getFastLog().tryWrite("io", "Duplicated bundle -> " + mainFile.getName()
                    + " (" + copy.getSortedSynonyms().size() + " resources)");
        } catch (IOException | JsonParseException | RuntimeException e) {
            master.getFastLog().tryWrite("io", "Bundle duplicate failed: " + e.getMessage());
            woodWindow.showErrorDialog("Error duplicating bundle: " + e.getMessage());
        }
    }

    /**
     * Runs the generator for the currently open bundle session (feature/generator-run-ui,
     * wjj docs/concepts/generator-as-model.md §6): the active tab file is the bundle's main file,
     * its parent folder is the bundle dir; delegates to {@link GeneratorRunAction}. Without an
     * open bundle the project sidebar's bundle popup offers the same action.
     */
    public void generateActiveBundle() {
        final EditBundle bundle = woodWindow.getEditBundle();
        final File activeFile = woodWindow.getActiveFile();
        if (bundle == null || activeFile == null) {
            woodWindow.showErrorDialog("No bundle is open - open a bundle first,\n"
                    + "or right-click a bundle in the project sidebar and choose 'Generate from bundle...'.");
            return;
        }
        GeneratorRunAction.runForBundle(woodWindow, woodWindow.getProjectRoot(), activeFile.getParentFile());
    }

    /**
     * Renames ONE item of the currently open bundle (feature: bundle item rename): the dialog picks the
     * provider synonym, the new name and an optional new full path; on "Rename" all references in the
     * bundle files are rewritten on disk and the open session is relabeled
     * ({@link BundleRenamer#rename}).
     */
    public void renameBundleItem() {
        final EditBundle bundle = woodWindow.getEditBundle();
        if (bundle == null) {
            woodWindow.showErrorDialog("No bundle is open - open a bundle first,\n"
                    + "or right-click a bundle in the project sidebar.");
            return;
        }
        final BundleRenameDialog.Result result = BundleRenameDialog.showDialog(woodWindow, bundle);
        if (result == null) {
            return; // cancelled
        }
        try {
            BundleRenamer.rename(bundle, result.oldSynonym(), result.newSynonym(), result.newPath());
            master.getFastLog().tryWrite("io", "Renamed bundle item " + result.oldSynonym()
                    + " -> " + result.newSynonym() + (result.newPath() != null ? " (" + result.newPath() + ")" : ""));
        } catch (IOException | JsonParseException | RuntimeException e) {
            master.getFastLog().tryWrite("io", "Bundle item rename failed: " + e.getMessage());
            woodWindow.showErrorDialog("Error renaming bundle item: " + e.getMessage());
        }
    }

    /**
     * "Copy as Path" of the Bundle menu: the physical path of the active bundle folder goes to
     * the clipboard; without an open bundle the sidebar-selected bundle/item node is used.
     */
    public void copyBundleAsPath() {
        DesktopSupport.copyAsPath(woodWindow, bundleMenuTarget());
    }

    /**
     * "Show in Explorer" of the Bundle menu: the active bundle folder (or the sidebar-selected
     * bundle/item) opens in the desktop's file manager.
     */
    public void showBundleInExplorer() {
        DesktopSupport.showInExplorer(woodWindow, bundleMenuTarget());
    }

    /**
     * The target of the Bundle menu's explorer helpers: the folder of the open bundle session,
     * otherwise the file of the node selected in the project sidebar.
     */
    private File bundleMenuTarget() {
        final EditBundle bundle = woodWindow.getEditBundle();
        if (bundle != null && bundle.getMainTree() != null
                && bundle.getMainTree().getOriginFile() != null) {
            return new File(bundle.getMainTree().getOriginFile()).getParentFile();
        }
        final ProjectTreeNode selected = woodWindow.getProjectSidebar().getSelectedNode();
        return selected != null ? selected.getFile() : null;
    }


    /**
     * Opens the tree diff view of the working copy against the file on disk (concepts doc/TreeDiffView.md and
     * docs/concepts/json-bundle.md (jsonCasted) save quadrant made visible): left = the live, editable working copy (ours), right =
     * the on the fly loaded disk version as the frozen theirs copy. With a retained import state the W3
     * classification runs - apply list = the external changes, conflicts = both sides edited, no-op = did the
     * same - and cherry picks take disk changes into the working copy (one undo step each); without a base
     * state the W2 comparison shows.
     *
     * @param trigger logging tag of the caller
     */
    public void diffActiveAgainstDisk(String trigger) {
        diskDiff(trigger, null, woodWindow.getActiveContainer());
    }


    public void chooseAndOpenProject() {
        projectActions().chooseAndOpenProject();
    }

    public void newProject() {
        projectActions().newProject();
    }

    public void createProjectAt(File folder) {
        projectActions().createProjectAt(folder);
    }

    public void openProject(File folder) {
        projectActions().openProject(folder);
    }

    public void addProjectFolder(PartitionType type) {
        projectActions().addProjectFolder(type);
    }

    public boolean addProjectFolderAt(String folderName, PartitionType type) {
        return projectActions().addProjectFolderAt(folderName, type);
    }

    public void addProjectBundle() {
        projectActions().addProjectBundle();
    }

    public boolean addProjectBundleAt(String bundleName) {
        return projectActions().addProjectBundleAt(bundleName);
    }

    public boolean addBundleTo(File hostFolder) {
        return projectActions().addBundleTo(hostFolder);
    }

    public boolean addProjectBundleIn(File hostFolder, String bundleName) {
        return projectActions().addProjectBundleIn(hostFolder, bundleName);
    }

    public boolean addSubfolderTo(File folder) {
        return projectActions().addSubfolderTo(folder);
    }

    public boolean addSubfolderAt(File folder, String name) {
        return projectActions().addSubfolderAt(folder, name);
    }

    public boolean addFileTo(File folder, String title, String suggestedName, String template) {
        return projectActions().addFileTo(folder, title, suggestedName, template);
    }

    public boolean addFileAt(File folder, String fileName, String template) {
        return projectActions().addFileAt(folder, fileName, template);
    }

    public boolean addBundleResourceTo(File bundleFolder) {
        return projectActions().addBundleResourceTo(bundleFolder);
    }

    public boolean addBundleResourceAt(File bundleFolder, String fileName) {
        return projectActions().addBundleResourceAt(bundleFolder, fileName);
    }

    public boolean setBundleMain(File bundleFolder, String fileName) {
        return projectActions().setBundleMain(bundleFolder, fileName);
    }

    public boolean setBundleMainAt(File bundleFolder, String fileName) {
        return projectActions().setBundleMainAt(bundleFolder, fileName);
    }

    public boolean registerBundleResourceAt(File bundleFolder, String fileName) {
        return projectActions().registerBundleResourceAt(bundleFolder, fileName);
    }

    /**
     * Opens the disk diff for the given tab (the tab popup entry), with a FORCED kind - the save conflict
     * offers the plain W2 user diff alongside the W3 merge view: left = the user's version, right = the disk
     * version, only the direct comparison marks, no merge classification.
     *
     * @param trigger logging tag of the caller
     * @param forcedKind W2 for the plain user diff, or null for the automatic kind (W3 with a base state)
     * @param container the tab whose tree is compared
     */
    public void diskDiff(String trigger, DiffViewController.Kind forcedKind,
            de.jare.tree.ui.JackEditTreeContainer container) {
        final EditTree ours = woodWindow.treeOf(container);
        final File file = woodWindow.fileOf(container);
        if (ours == null) {
            woodWindow.showErrorDialog("No editor tree to compare.");
            return;
        }
        if (file == null || !file.exists()) {
            woodWindow.showErrorDialog("This tab has no file on disk - nothing to compare.");
            return;
        }
        try {
            final EditTree disk = JsonTreeConverter.fromJsonFile(file);
            if (disk == null || disk.getRoot() == null) {
                woodWindow.showErrorDialog("Could not load the disk version of " + file.getName() + ".");
                return;
            }
            final DiffViewController.Kind kind = forcedKind != null ? forcedKind
                    : (ours.hasBaseSnapshot()
                        ? DiffViewController.Kind.W3 : DiffViewController.Kind.W2);
            if (container == null) {
                return;
            }
            DiffViewController.showContainerTab(container);
            container.getDiffController().open(ours, disk.getRoot(), kind);
            master.getFastLog().tryWrite("io", trigger + ": diff " + kind.getBadge()
                    + " working copy vs disk (" + file.getName() + ")");
        } catch (IOException | JsonParseException e) {
            master.getFastLog().tryWrite("io", "Disk diff failed: " + e.getMessage());
            woodWindow.showErrorDialog("Diff against disk failed: " + e.getMessage());
        }
    }

    public void saveActiveFile() {
        saveActions().saveActiveFile();
    }

    public void saveTab(de.jare.tree.ui.JackEditTreeContainer container) {
        saveActions().saveTab(container);
    }

    public void saveActiveFileAs() {
        saveActions().saveActiveFileAs();
    }

    public void saveTabAs(de.jare.tree.ui.JackEditTreeContainer container) {
        saveActions().saveTabAs(container);
    }

    /**
     * @param descriptionFilePath
     * @param org
     * @return
     */
    public File choseDescriptionFile(String descriptionFilePath, String org) {

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Descripcion of: " + org);
        chooser.setFileFilter(new FileNameExtensionFilter("JSON files", "json"));

        int result = chooser.showOpenDialog(woodWindow);
        return result == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile() : null;
    }

}
