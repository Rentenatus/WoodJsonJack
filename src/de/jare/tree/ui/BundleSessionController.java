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

/**
 * Bundle session controller of the {@link WoodWindow} (concept doc/JSON_BUNDLE.md): opens and closes the
 * bundle session, wires the dependencies panes and the change propagation across the session trees and
 * refreshes the outdated markers of the session tabs. Split out of {@link WoodWindow}, which keeps thin
 * delegates for the public methods, so callers stay unchanged.
 */
public class BundleSessionController {

    private final WoodWindow window;

    public BundleSessionController(WoodWindow window) {
        this.window = window;
    }

    /**
     * The editors of all tabs whose tree belongs to the open bundle session (main + provider
     * trees) - the bundle search scope (concept CONCEPT_SearchScopes.md §4).
     *
     * @return the bundle tab editors, empty when no bundle is open
     */
    List<TreeFocusComponent> bundleEditors() {
        final List<TreeFocusComponent> editors = new ArrayList<>();
        if (window.editBundle == null) {
            return editors;
        }
        for (final JackEditTreeContainer container : window.editorTrees) {
            final EditTree tree = window.treeOf(container);
            if (tree == null) {
                continue;
            }
            if (tree == window.editBundle.getMainTree()) {
                editors.add(container.getLeftTree());
                continue;
            }
            try {
                for (final String synonym : window.editBundle.getSortedSynonyms()) {
                    if (window.editBundle.findBySynonym(synonym) == tree) {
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
     * isolated source (concept docs/concepts/CONCEPT_ProjectView.md, phase 9 - an old version to look at)
     * opens completely read-only: the main tree is a view like the provider trees, no editor
     * action writes into it.
     *
     * @param mainFile the bundle's main file (tab identity)
     * @param bundle the bundle session to open
     * @param mainReadonly true when the main tree opens as a read-only view
     * @throws JsonParseException if wiring the session fails
     */
    public void openBundle(File mainFile, EditBundle bundle, boolean mainReadonly) throws JsonParseException {
        if (window.editBundle != null) {
            window.editBundle.close();
        }
        window.editBundle = bundle;
        if (window.validationMarkerBridge != null) {
            window.validationMarkerBridge.setBundle(bundle);
        }

        window.addEditorTab(mainFile, bundle.getMainTree(), null, mainReadonly);
        for (final String synonym : bundle.getSortedSynonyms()) {
            final EditTree tree = bundle.findBySynonym(synonym);
            if (tree == null || tree == bundle.getMainTree()) {
                continue;
            }
            final File treeFile = resourceFileOf(tree);
            window.addEditorTab(treeFile, tree, "[" + synonym + "]", true);
        }
        wireChangePropagation(bundle);
        for (final JackEditTreeContainer container : window.editorTrees) {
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
    void wireDependenciesController(JackEditTreeContainer container) {
        final DependenciesPaneController controller = container.getDependenciesController();
        if (controller == null) {
            return;
        }
        controller.setBundle(window.editBundle);
        controller.setTreeOpener(synonym -> openProviderTree(container, synonym));
        // Model pane mode (concept docs/concepts/CONCEPT_ModelView.md): all tabs share the model cache,
        // and tabs without their own _woodModel fall back to the bundle main tree's description
        container.getModelController().setModelCache(window.modelCache);
        container.getModelController().setBundle(window.editBundle);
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
        if (window.editBundle != null) {
            return window.editBundle.findBySynonym(synonym);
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
                        // navigation to an already open file only selects its tab - no second
                        // (isolated) copy, no warning (the explicit open paths warn instead)
                        if (window.selectOpenTab(file)) {
                            final JackEditTreeContainer open = window.findContainerByFile(file);
                            return open != null && open.getLeftTree().getModel() != null
                                    ? open.getLeftTree().getModel().getEditTree() : null;
                        }
                        final JackEditTreeContainer before = window.getActiveContainer();
                        window.getMainActions().loadJsonFile(file);
                        final JackEditTreeContainer after = window.getActiveContainer();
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
        for (final JackEditTreeContainer container : window.editorTrees) {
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
        for (final JackEditTreeContainer container : window.editorTrees) {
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
            window.changePropagationListeners.add(propagationListener); // strong ref: the orator holds weak refs only
            window.jackmaster.getUndoManager().getManagerFor(container.getLeftTree().getModel()).getHistory()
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
        window.jackmaster.getFastLog().tryWrite("io", "Change of '" + changedSynonym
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
        return window.editBundle;
    }

    /**
     * @return the undo manager of the window (the command funnels of the editors live here)
     */
    /**
     * Closes the open bundle session (releases the shared trees and the parse bundle). The editor tabs keep
     * their views - the session ends, the windows do what their user wants with them.
     */
    public void closeBundle() {
        if (window.editBundle != null) {
            window.editBundle.close();
            window.editBundle = null;
        }
    }

    private static File resourceFileOf(EditTree tree) {
        if (tree == null || tree.getOriginFile() == null) {
            return null;
        }
        return new File(tree.getOriginFile());
    }

    /**
     * Tells whether the tree belongs to the open bundle session - session trees stay alive after their tab
     * closes (the session owns them, they come back via promote).
     */
    boolean isSessionTree(EditTree tree) {
        if (window.editBundle == null || tree == null) {
            return false;
        }
        if (window.editBundle.getMainTree() == tree) {
            return true;
        }
        try {
            for (final String synonym : window.editBundle.getSortedSynonyms()) {
                if (tree == window.editBundle.findBySynonym(synonym)) {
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
            final JScrollPane pane = window.containerPanes.get(open);
            if (pane != null) {
                window.centerTabs.setSelectedComponent(pane);
            }
            return;
        }
        window.addEditorTab(resourceFileOf(tree), tree, "[" + synonym + "]", true);
    }

    JackEditTreeContainer findContainerOf(EditTree tree) {
        for (final JackEditTreeContainer container : window.editorTrees) {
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
        for (final Map.Entry<JackEditTreeContainer, String> entry : window.containerTitles.entrySet()) {
            final JackEditTreeContainer container = entry.getKey();
            final EditTree tree = container.getLeftTree() != null
                    && container.getLeftTree().getModel() != null
                            ? container.getLeftTree().getModel().getEditTree() : null;
            final String title = tree != null && tree.isOutdated()
                    ? entry.getValue() + "  (outdated)" : entry.getValue();
            final JScrollPane pane = window.containerPanes.get(container);
            if (pane == null) {
                continue;
            }
            final int index = window.centerTabs.indexOfComponent(pane);
            if (index >= 0) {
                // the header component carries the title label - find it and update its text
                final java.awt.Component header = window.centerTabs.getTabComponentAt(index);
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

}
