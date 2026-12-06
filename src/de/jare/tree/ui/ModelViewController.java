/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.tree.control.model.JackTreeModel;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * Controller of the Model pane mode (concept docs/koncepts/CONCEPT_ModelView.md): the right pane shows
 * the model description file as its own read-only {@link EditTree}. {@link #activate()} loads (or reuses
 * from the cache) the description of the left tree and swaps it into the right tree; the model banner
 * names the file. Selection sync (left click &rarr; declaration right) is the next step.
 *
 * @author Janusch Rentenatus
 */
public class ModelViewController {

    /**
     * Cache entry: the loaded model tree plus the file stamp it was loaded from. A cache hit requires
     * an unchanged mtime AND size, so an edited description reloads on the next open.
     */
    public record CachedEntry(long lastModified, long size, EditTree tree) {
    }

    private final JackEditTreeContainer container;
    private Map<String, CachedEntry> cache = new HashMap<>();
    private boolean active;
    private EditTree modelTree;
    private String modelFileName = "";

    /**
     * Creates the controller for the given container. Not active until {@link #activate()}.
     *
     * @param container the editor container whose left/right trees this controller drives
     */
    public ModelViewController(JackEditTreeContainer container) {
        this.container = container;
    }

    /**
     * Sets the shared model cache (keyed by canonical path). When unset, a private cache is used.
     *
     * @param cache the shared cache, or null to reset to a private one
     */
    public void setModelCache(Map<String, CachedEntry> cache) {
        this.cache = cache != null ? cache : new HashMap<>();
    }

    /**
     * @return true while the model mode is active.
     */
    public boolean isActive() {
        return active;
    }

    /**
     * Activates the mode and loads the description of the left tree into the right pane.
     */
    public void activate() {
        if (active) {
            return;
        }
        active = true;
        openModelForLeftTree();
    }

    /**
     * Deactivates the mode. The right pane keeps the model tree until another mode swaps it.
     */
    public void deactivate() {
        active = false;
    }

    /**
     * Loads (or reuses) the description file of the left tree into the right pane.
     *
     * @return true when a model tree is shown; false when the left tree carries no description path.
     */
    public boolean openModelForLeftTree() {
        final EditTree left = leftEditTree();
        final String path = left != null ? left.getDescriptionFilePath() : null;
        if (path == null || path.isBlank()) {
            setBanner(" MODEL (keine Description) ");
            return false;
        }
        return openModel(new File(path));
    }

    /**
     * Loads the given description file into the right pane (read-only), reusing the cache when the
     * file is unchanged since the last load.
     *
     * @param descrFile the description file, not null.
     * @return true when the model tree is shown; false on a read/parse error.
     */
    public boolean openModel(File descrFile) {
        try {
            final String key = descrFile.getCanonicalPath();
            final long mtime = descrFile.lastModified();
            final long size = descrFile.length();
            final CachedEntry hit = cache.get(key);
            final EditTree tree;
            if (hit != null && hit.lastModified() == mtime && hit.size() == size) {
                tree = hit.tree();
            } else {
                tree = JsonTreeConverter.fromJsonFile(descrFile);
                cache.put(key, new CachedEntry(mtime, size, tree));
            }
            modelTree = tree;
            modelFileName = descrFile.getName();
            container.getRightTree().getTree().setModel(new JackTreeModel(tree));
            container.getRightTree().setReadonly(true);
            container.getRightTree().refreshResourceInfo();
            setBanner(" MODEL: " + modelFileName + " ");
            return true;
        } catch (Exception ex) {
            setBanner(" MODEL: " + descrFile.getName() + " (Lesefehler)");
            return false;
        }
    }

    /**
     * @return the currently shown model tree, or null when none was loaded.
     */
    public EditTree getModelTree() {
        return modelTree;
    }

    /**
     * @return the file name of the shown model, or an empty string.
     */
    public String getModelFileName() {
        return modelFileName;
    }

    private void setBanner(String text) {
        final javax.swing.JLabel label = container.getModelBannerLabel();
        if (label != null) {
            label.setText(text);
        }
    }

    private EditTree leftEditTree() {
        final JackTreeModel model = container.getLeftTree().getModel();
        return model != null ? model.getEditTree() : null;
    }
}
