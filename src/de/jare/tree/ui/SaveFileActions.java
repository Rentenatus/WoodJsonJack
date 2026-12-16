/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNode;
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
import de.jare.tree.control.model.JackTreeModel;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Save actions of the main window: save / save-as of the active tab or an explicit tab, the actual
 * tree write (streaming writer, atomic), the save guard (validation problems block the write), the
 * disk-conflict decision dialog and the merge-base refresh after a successful save. Split out of
 * {@link JackMainActions}, which keeps the facade.
 */
public class SaveFileActions {

    private final WoodWindow woodWindow;
    private final JackMasterControl master;
    private final JackMainActions mainActions;

    public SaveFileActions(WoodWindow woodWindow, JackMasterControl master, JackMainActions mainActions) {
        this.woodWindow = woodWindow;
        this.master = master;
        this.mainActions = mainActions;
    }

    /**
     * Saves the tree of the active editor tab into its file. Without a known file (the tree was not loaded
     * from disk) the save-as dialog is shown instead.
     */
    public void saveActiveFile() {
        saveTab(woodWindow.getActiveContainer());
    }

    /**
     * Saves the tree of the given editor tab into its file. Without a known file (the tree was not loaded
     * from disk) the save-as dialog is shown instead.
     *
     * @param container the tab to save, may be null (nothing happens then)
     */
    public void saveTab(de.jare.tree.ui.JackEditTreeContainer container) {
        if (container == null) {
            return;
        }
        final File target = woodWindow.fileOf(container);
        if (target == null) {
            saveTabAs(container);
            return;
        }
        writeTree(target, container);
    }

    /**
     * Saves the tree of the active editor tab into a file chosen in a save dialog. The chosen file is remembered
     * for the tab so the next save overwrites it.
     */
    public void saveActiveFileAs() {
        saveTabAs(woodWindow.getActiveContainer());
    }

    /**
     * Saves the tree of the given editor tab into a file chosen in a save dialog. The chosen file is remembered
     * for the tab so the next save overwrites it.
     *
     * @param container the tab to save, may be null (nothing happens then)
     */
    public void saveTabAs(de.jare.tree.ui.JackEditTreeContainer container) {
        if (container == null) {
            return;
        }
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save JSON file...");
        chooser.setFileFilter(new FileNameExtensionFilter("JSON files", "json"));
        if (chooser.showSaveDialog(woodWindow) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        if (!target.getName().toLowerCase().endsWith(".json")) {
            target = new File(target.getParentFile(), target.getName() + ".json");
        }
        if (target.exists()) {
            final int answer = JOptionPane.showConfirmDialog(woodWindow,
                    "The file already exists. Overwrite?", "Save As...",
                    JOptionPane.YES_NO_OPTION);
            if (answer != JOptionPane.YES_OPTION) {
                return;
            }
        }
        if (writeTree(target, container)) {
            woodWindow.setFileOf(container, target);
        }
    }

    /**
     * Writes the tree of the given editor tab with the tree writer (composite keys, transient filter) - behind
     * the save guard of the bundle concept (docs/konzepte/JSON_BUNDLE.md (jsonCasted)): the two state axes of the tree decide
     * whether the plain overwrite is allowed. Only the EDITED+OUTDATED conflict asks: merge over the existing
     * 3-way rails (base = retained import state, ours = the tree, theirs = the external file), overwrite anyway,
     * or discard the own edits.
     *
     * @param target the file to write
     * @param container the tab whose tree is written
     * @return true when the tree was written, false on error or without a tree
     */
    private boolean writeTree(File target, de.jare.tree.ui.JackEditTreeContainer container) {
        final EditTree tree = woodWindow.treeOf(container);
        if (tree == null) {
            return false;
        }
        if (!saveGuardAllows(tree, target)) {
            return false;
        }
        try {
            EditTreeWriter.toJsonFile(target, tree);
            refreshMergeBaseAfterSave(tree, target);
            woodWindow.persistChangeJournal(container, target);
            master.getFastLog().tryWrite("io", "Saved " + target.getName());
            // the save refreshed the fingerprint - the (outdated) markers may go
            woodWindow.refreshOutdatedMarkers();
            // project document round trip (concept docs/konzepte/CONCEPT_ProjectView.md section 12, phase 4):
            // a save of .wood/project.json re-projects the sidebar
            if (woodWindow.getProjectSidebar().isProjectDocumentFile(target)) {
                woodWindow.getProjectSidebar().refreshProject();
            }
            return true;
        } catch (IOException e) {
            master.getFastLog().tryWrite("io", "Save failed: " + target.getName() + " - " + e.getMessage());
            woodWindow.showErrorDialog("Error saving file: " + e.getMessage());
            return false;
        }
    }

    /**
     * The save guard quadrant (concept docs/konzepte/JSON_BUNDLE.md (jsonCasted), SaveGuard): CLEAN+CURRENT and EDITED+CURRENT allow
     * the plain save; CLEAN+OUTDATED offers the re-import (no user work at risk, the external change wins);
     * EDITED+OUTDATED is the real conflict - never a blind overwrite, the decision runs on the existing merge
     * rails and asks.
     *
     * @param tree the tree about to be written
     * @param target the file it would be written to
     * @return true when the save may proceed (possibly after a merge or an explicit overwrite)
     */
    private boolean saveGuardAllows(EditTree tree, File target) {
        switch (SaveGuard.decide(tree)) {
            case NOTHING_TO_DO:
            case PROCEED_SAVE:
                return true;
            case REIMPORT: {
                final int answer = JOptionPane.showConfirmDialog(woodWindow,
                        "The file changed externally; your tree has no unsaved changes.\n"
                        + "Reload the file (the external change wins)?",
                        "File changed externally", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (answer == JOptionPane.YES_OPTION) {
                    reloadActiveTab(target);
                }
                return false;
            }
            case CONFLICT:
            default:
                return conflictDecision(tree, target);
        }
    }

    /**
     * The EDITED+OUTDATED conflict decision: the 3-way diff view of the working copy against the disk version
     * (the merge IS the cherry picking there - conflicts show as conflict marks, take theirs equals a pick,
     * keep mine equals leaving it), overwrite anyway (the external change is lost), discard the own edits
     * (reload) or cancel.
     *
     * @param tree the tree with unsaved edits
     * @param target the externally changed file
     * @return true only when the chosen path ends in a plain save of the tree (overwrite)
     */
    private boolean conflictDecision(EditTree tree, File target) {
        final Object[] options = {"Merge (3-way)", "User diff (W2)", "Overwrite anyway",
            "Discard my edits", "Cancel"};
        final int answer = JOptionPane.showOptionDialog(woodWindow,
                "The file changed externally while you have unsaved edits.\n"
                + "Merge opens the 3-way diff view (base = import state, ours = your tree, theirs = the disk)"
                + " - the cherry picks there are the merge.\n"
                + "User diff shows the plain comparison (your version vs. the disk), the pure look.\n"
                + "Overwrite the external change, or discard your edits?",
                "Save conflict", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                null, options, options[0]);
        switch (answer) {
            case 0:
                mainActions.diffActiveAgainstDisk("save conflict");
                return false;
            case 1:
                mainActions.diskDiff("save conflict user diff", DiffViewController.Kind.W2,
                        woodWindow.getActiveContainer());
                return false;
            case 2:
                return true;
            case 3:
                reloadActiveTab(target);
                return false;
            default:
                return false;
        }
    }

    /**
     * Replaces the active tab's tree with a fresh import of the file (CLEAN+OUTDATED re-import and "discard my
     * edits"): no user work at risk in both cases, the external file state wins.
     */
    private void reloadActiveTab(File target) {
        try {
            final EditTree fresh = JsonTreeConverter.fromJsonFile(target);
            if (fresh == null) {
                return;
            }
            final JackEditTreeContainer container = woodWindow.getActiveContainer();
            if (container == null) {
                return;
            }
            container.getLeftTree().getTree().setModel(new JackTreeModel(fresh));
            container.getLeftTree().refreshResourceInfo();
            master.getFastLog().tryWrite("io", "Re-imported " + target.getName());
        } catch (IOException | JsonParseException e) {
            woodWindow.showErrorDialog("Reload failed: " + e.getMessage());
        }
    }

    /**
     * R4 of the tree diff concept (docs/konzepte/TREE_DIFF.md (jsonCasted) in jsonCasted): the saved file is the new merge base, so the
     * next 3-way analysis runs against what is on disk. A failed refresh is logged, never fatal — the old base
     * stays.
     *
     * @param tree the tree that was just written
     * @param target the file it was written to
     */
    private void refreshMergeBaseAfterSave(EditTree tree, File target) {
        try {
            // no re-parse of the saved file (CONCEPT_ModelEditor.md §1.1): the just-written file is
            // copied to the sidecar base, the DOM is dropped - the base is re-parsed lazily only
            // when a 3-way merge actually runs
            tree.adoptSavedBaseFile(target);
        } catch (IOException e) {
            master.getFastLog().tryWrite("io",
                    "Merge base refresh failed: " + target.getName() + " - " + e.getMessage());
        }
    }

}
