/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.ProjectFileService;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The dry planning of a bundle clone (concept: docs/concepts/CONCEPT_ProjectView.md, section 5): new sibling
 * under the sibling convention with the first free name suffix, the descriptor travels with
 * the copy and its {@code name} is rewritten. Two modes: deep (default) copies the linked
 * files into the clone and rewrites the links, shallow references them in place - except the
 * main file, which is always copied into the clone. This class only plans - the execution
 * follows with phase 6 of the implementation plan.
 *
 * @author Janusch Rentenatus
 */
public final class BundleClonePlanner {

    /**
     * The first suffix of the sibling convention (concept section 5): {@code config1_copy}.
     */
    public static final String COPY_SUFFIX = "_copy";

    private static final ProjectFileService PROJECT_SERVICE = new ProjectFileService();

    private BundleClonePlanner() {
        // static helper - no instances
    }

    /**
     * One row of the mixed clone dialog's item table: the bundle itself, its main file, or one
     * external provider file with the synonym of its first reference.
     */
    public static class CloneItem {

        /**
         * The row kind: the bundle folder itself, its main file, or an external provider.
         */
        public enum Kind {
            BUNDLE, MAIN, PROVIDER
        }

        private final Kind kind;
        private final String label;
        private final String oldName;
        private final File external;

        private CloneItem(Kind kind, String label, String oldName, File external) {
            this.kind = kind;
            this.label = label;
            this.oldName = oldName;
            this.external = external;
        }

        public Kind getKind() {
            return kind;
        }

        /**
         * @return the display label: "bundle", "main" or the provider synonym
         */
        public String getLabel() {
            return label;
        }

        /**
         * @return the old name: the folder name, the main file name or the external file name
         */
        public String getOldName() {
            return oldName;
        }

        /**
         * @return the external file to relocate, or null for the bundle row and for a main inside
         * the bundle folder (the folder copy carries it)
         */
        public File getExternal() {
            return external;
        }

        /**
         * @return true when the row must be deep copied: the bundle itself and the main always are
         */
        public boolean isForcedDeep() {
            return kind != Kind.PROVIDER;
        }
    }

    /**
     * Lists the items of the mixed clone dialog (dry - no file system write): row 0 is the bundle
     * itself, then the main file, then every distinct external provider file of the bundle's JSON
     * references.
     *
     * @param sourceFolder the bundle to clone
     * @return the table rows, never null
     */
    public static List<CloneItem> planItems(File sourceFolder) throws IOException {
        final List<CloneItem> items = new ArrayList<>();
        items.add(new CloneItem(CloneItem.Kind.BUNDLE, "bundle", sourceFolder.getName(), null));
        final File externalMain = BundleCloner.externalMainFile(sourceFolder);
        items.add(new CloneItem(CloneItem.Kind.MAIN, "main", mainNameOf(sourceFolder), externalMain));
        for (Map.Entry<File, String> e : BundleCloner.externalProviderEntries(sourceFolder).entrySet()) {
            items.add(new CloneItem(CloneItem.Kind.PROVIDER, e.getValue(), e.getKey().getName(), e.getKey()));
        }
        return items;
    }

    /**
     * The declared main name of the bundle's descriptor (the plain name, not the resolved file).
     */
    private static String mainNameOf(File sourceFolder) throws IOException {
        try {
            final BundleDescriptor descriptor = PROJECT_SERVICE.loadBundleDescriptor(sourceFolder);
            final String main = descriptor.getMain();
            return main != null ? new File(main).getName() : "-";
        } catch (Exception e) {
            throw new IOException("The source bundle descriptor could not be read: " + e.getMessage(), e);
        }
    }

    /**
     * A dry clone plan: what a clone of the source bundle would be - nothing of it executes.
     */
    public static class ClonePlan {

        private final File sourceFolder;
        private final File targetFolder;
        private final boolean deep;
        private final List<String> notes = new ArrayList<>();

        private ClonePlan(File sourceFolder, File targetFolder, boolean deep) {
            this.sourceFolder = sourceFolder;
            this.targetFolder = targetFolder;
            this.deep = deep;
            notes.add("The bundle folder is copied completely - the descriptor travels with it.");
            notes.add("The name in the descriptor is rewritten to \"" + targetFolder.getName() + "\".");
            if (deep) {
                notes.add("Deep: linked files are copied into the clone, the links are rewritten to the copies.");
            } else {
                notes.add("Shallow: linked files stay referenced in place - the links keep pointing at the original.");
                notes.add("Exception: the main file is always copied into the clone - the clone owns its main JSON.");
            }
        }

        public File getSourceFolder() {
            return sourceFolder;
        }

        public File getTargetFolder() {
            return targetFolder;
        }

        public boolean isDeep() {
            return deep;
        }

        public List<String> getNotes() {
            return new ArrayList<>(notes);
        }

        /**
         * @return true when the copy would be refused: the destination exists or the source
         * has no parent folder to sit next to
         */
        public boolean isRefused() {
            return targetFolder == null || targetFolder.exists();
        }

        /**
         * @return the refusal reason when {@link #isRefused()} is true, or null
         */
        public String refusalReason() {
            if (targetFolder == null) {
                return "The source bundle has no parent folder - no sibling convention possible.";
            }
            if (targetFolder.exists()) {
                return "The destination already exists: " + targetFolder.getName();
            }
            return null;
        }

    }

    /**
     * Plans the clone (dry - no file system write): the sibling convention picks
     * {@code <name>_copy}, then {@code <name>_2}, {@code <name>_3}, ... - the first free name.
     *
     * @param sourceFolder the bundle to clone
     * @param deep true for the deep mode (default), false for the shallow mode
     * @return the dry plan of the clone
     */
    public static ClonePlan plan(File sourceFolder, boolean deep) {
        return plan(sourceFolder, deep, null);
    }

    /**
     * Plans the clone with an explicit target name (dry - no file system write): a desired name
     * is used as typed and refused when taken - no silent chaining; null/blank falls back to the
     * sibling convention's first free name.
     *
     * @param sourceFolder the bundle to clone
     * @param deep true for the deep mode (default), false for the shallow mode
     * @param desiredName the desired target folder name, or null/blank for the sibling convention
     * @return the dry plan of the clone
     */
    public static ClonePlan plan(File sourceFolder, boolean deep, String desiredName) {
        return new ClonePlan(sourceFolder, findTargetFolder(sourceFolder, desiredName), deep);
    }

    /**
     * The target folder of a plan: the desired name as typed when given, otherwise the sibling
     * convention's first free name.
     */
    private static File findTargetFolder(File sourceFolder, String desiredName) {
        if (desiredName != null && !desiredName.isBlank()) {
            final File parent = sourceFolder.getParentFile();
            return parent == null ? null : new File(parent, desiredName.trim());
        }
        return findFreeSiblingFolder(sourceFolder);
    }

    /**
     * The sibling convention (concept section 5): the clone lands inside the same partition,
     * next to the original - first candidate {@code <name>_copy}, then {@code <name>_2},
     * {@code <name>_3}, ... until a free name is found.
     *
     * @param sourceFolder the folder whose sibling is sought
     * @return the free sibling folder, or null when the source has no parent
     */
    public static File findFreeSiblingFolder(File sourceFolder) {
        File parent = sourceFolder.getParentFile();
        if (parent == null) {
            return null;
        }
        String name = sourceFolder.getName();
        File candidate = new File(parent, name + COPY_SUFFIX);
        int count = 2;
        while (candidate.exists()) {
            candidate = new File(parent, name + "_" + count);
            count++;
        }
        return candidate;
    }

}
