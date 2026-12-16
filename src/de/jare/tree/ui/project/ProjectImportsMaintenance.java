/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.BundleImport;
import de.jare.jsoncasted.project.Partition;
import de.jare.jsoncasted.project.PartitionType;
import de.jare.jsoncasted.project.ProjectDocument;
import de.jare.jsoncasted.project.ProjectFileService;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Project-wide maintenance of the descriptor imports (concept
 * docs/concepts/CONCEPT_ProjectImports.md, section 6 - rename rule): the identity of a link is
 * the bundle NAME, so a bundle rename must rewrite the {@code bundle} fields of every importer in
 * the project. The scan sees the LIVE partitions only - isolated sources are view-only old
 * worlds and never take part (same rule as the version conflict scan).
 *
 * @author Janusch Rentenatus
 */
public final class ProjectImportsMaintenance {

    private ProjectImportsMaintenance() {
        // static helper - no instances
    }

    /**
     * Rewrites every {@code imports[].bundle} entry equal to {@code oldBundleName} to
     * {@code newBundleName} in the descriptors of all bundles of the project's live partitions.
     * The {@code path}/{@code version} channels travel unchanged - the name is the identity.
     *
     * @param projectRoot the folder that contains .wood/project.json, not null.
     * @param oldBundleName the old bundle name, not null.
     * @param newBundleName the new bundle name, not null.
     * @return the number of rewritten import entries.
     * @throws IOException when a touched descriptor cannot be written.
     */
    public static int rewriteImporterNames(File projectRoot, String oldBundleName, String newBundleName)
            throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot must not be null");
        Objects.requireNonNull(oldBundleName, "oldBundleName must not be null");
        Objects.requireNonNull(newBundleName, "newBundleName must not be null");
        final ProjectFileService service = new ProjectFileService();
        final ProjectDocument document;
        try {
            document = service.loadProject(projectRoot);
        } catch (Exception unreadable) {
            throw new IOException("The project document cannot be read: " + unreadable.getMessage(), unreadable);
        }
        int rewritten = 0;
        for (Partition partition : document.getRoots()) {
            if (partition.getType() == PartitionType.ISOLATED) {
                continue; // view-only old world - never part of the identity wiring
            }
            final File partitionFolder = partition.resolve(projectRoot);
            if (partitionFolder != null && partitionFolder.isDirectory()) {
                rewritten += rewriteInTree(service, partitionFolder, oldBundleName, newBundleName);
            }
        }
        return rewritten;
    }

    private static int rewriteInTree(ProjectFileService service, File folder,
            String oldBundleName, String newBundleName) throws IOException {
        int rewritten = 0;
        if (service.getBundleDescriptorFile(folder).isFile()) {
            try {
                final BundleDescriptor descriptor = service.loadBundleDescriptor(folder);
                boolean changed = false;
                for (BundleImport entry : descriptor.getImports()) {
                    if (entry != null && oldBundleName.equals(entry.getBundle())) {
                        entry.setBundle(newBundleName);
                        changed = true;
                        rewritten++;
                    }
                }
                if (changed) {
                    service.saveBundleDescriptor(folder, descriptor);
                }
            } catch (IOException e) {
                throw e;
            } catch (Exception unreadable) {
                // a broken descriptor is reported elsewhere - the maintenance stays honest and skips it
            }
        }
        final File[] entries = folder.listFiles();
        if (entries != null) {
            final List<File> subFolders = new ArrayList<>();
            for (File entry : entries) {
                if (entry.isDirectory()) {
                    subFolders.add(entry);
                }
            }
            for (File sub : subFolders) {
                rewritten += rewriteInTree(service, sub, oldBundleName, newBundleName);
            }
        }
        return rewritten;
    }
}
