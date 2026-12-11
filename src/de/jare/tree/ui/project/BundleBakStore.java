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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The bundle BAK store (concept docs/concepts/CONCEPT_ProjectImports.md, section 10): a snapshot of a
 * whole bundle - descriptor plus files, a self-contained deep copy - below
 * {@code .wood/bak/<bundleName>/<contentHash>/}. The stand name IS the content hash of the folder:
 * an unchanged bundle re-snapshots to the SAME stand (dedupe for free, only the timestamp sidecar is
 * refreshed), a changed bundle gets a new stand. Stands are frozen: they mount as ISOLATED partitions
 * (view-only, read-only, never wired into the import system) and diff against the working tree. Pruning
 * keeps the newest {@link #DEFAULT_KEEP} stands per bundle (analog the base sidecar pruning of
 * {@code BaseSnapshotFiles}).
 *
 * @author Janusch Rentenatus
 */
public final class BundleBakStore {

    /** The BAK root below {@code .wood}, next to {@code cache} and {@code tmp}. */
    public static final String BAK_FOLDER = "bak";

    /** Default stands kept per bundle before the oldest are pruned. */
    public static final int DEFAULT_KEEP = 20;

    /** Length of the hash prefix used as the stand folder name. */
    private static final int HASH_PREFIX = 16;

    private BundleBakStore() {
        // static helper - no instances
    }

    /**
     * One BAK stand: the frozen bundle copy folder, its content-hash name and its timestamp
     * (the stand folder's last-modified, refreshed on every re-snapshot of the same content).
     */
    public static final class BakStand {

        private final File folder;
        private final String hash;

        BakStand(File folder, String hash) {
            this.folder = folder;
            this.hash = hash;
        }

        public File getFolder() {
            return folder;
        }

        public String getHash() {
            return hash;
        }

        /** @return the stand's timestamp (folder last-modified), refreshed on reuse */
        public long getCreatedMillis() {
            return folder.lastModified();
        }

        /** @return the bundle main file of the stand, or null when the descriptor is unreadable */
        public File getMainFile(ProjectFileService service) {
            try {
                final BundleDescriptor descriptor = service.loadBundleDescriptor(folder);
                return descriptor.getMain() != null ? new File(folder, descriptor.getMain()) : null;
            } catch (Exception unreadable) {
                return null;
            }
        }
    }

    /**
     * The BAK root of one bundle: {@code .wood/bak/<name-path>/} (dots in bundle names become
     * separators, like the import cache).
     */
    public static File bakRoot(File projectRoot, String bundleName) {
        return new File(new File(new File(projectRoot, ProjectFileService.PROJECT_FOLDER), BAK_FOLDER),
                bundleName.replace('.', File.separatorChar));
    }

    /**
     * Snapshots the bundle: deep-copies the folder into the stand named by its content hash
     * (an existing stand of the same content is reused, only refreshed), then prunes to
     * {@link #DEFAULT_KEEP} stands.
     *
     * @param projectRoot the folder that contains .wood/project.json, not null.
     * @param bundleFolder the bundle folder to snapshot, not null.
     * @return the stand folder (the frozen copy), not null.
     * @throws IOException when the copy fails.
     */
    public static File snapshot(File projectRoot, File bundleFolder) throws IOException {
        return snapshot(projectRoot, bundleFolder, DEFAULT_KEEP);
    }

    /**
     * Snapshots the bundle with an explicit keep count.
     *
     * @return the stand folder (the frozen copy), not null.
     */
    public static File snapshot(File projectRoot, File bundleFolder, int keep) throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot must not be null");
        Objects.requireNonNull(bundleFolder, "bundleFolder must not be null");
        final String bundleName = bundleNameOf(bundleFolder);
        final String hash = contentHash(bundleFolder);
        final File stand = new File(bakRoot(projectRoot, bundleName), hash);
        if (!stand.isDirectory()) {
            copyFolder(bundleFolder, stand);
        }
        stand.setLastModified(System.currentTimeMillis()); // reuse refreshes the timestamp
        prune(projectRoot, bundleName, keep);
        return stand;
    }

    /**
     * Lists the stands of one bundle, newest first.
     *
     * @param projectRoot the folder that contains .wood/project.json, not null.
     * @param bundleName the bundle name, not null.
     * @return the stands, newest first, empty when none.
     */
    public static List<BakStand> stands(File projectRoot, String bundleName) {
        final File root = bakRoot(projectRoot, bundleName);
        final List<BakStand> stands = new ArrayList<>();
        final File[] entries = root.listFiles();
        if (entries != null) {
            for (File entry : entries) {
                if (entry.isDirectory()) {
                    stands.add(new BakStand(entry, entry.getName()));
                }
            }
        }
        stands.sort(Comparator.comparingLong(BakStand::getCreatedMillis).reversed());
        return stands;
    }

    /**
     * Prunes the stands of one bundle to the newest {@code keep}.
     *
     * @return the number of deleted stands.
     */
    public static int prune(File projectRoot, String bundleName, int keep) throws IOException {
        final List<BakStand> all = stands(projectRoot, bundleName); // newest first
        int deleted = 0;
        for (int i = keep; i < all.size(); i++) {
            deleteRecursively(all.get(i).getFolder());
            deleted++;
        }
        return deleted;
    }

    /**
     * The content hash of a folder: SHA-256 over every file's relative path and content, files
     * walked in sorted order - stable across runs and machines for the same content, and a
     * single changed byte changes the hash (a new stand).
     */
    public static String contentHash(File folder) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 not available", e);
        }
        final List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(folder.toPath())) {
            walk.filter(Files::isRegularFile).forEach(files::add);
        }
        files.sort(Comparator.comparing(p -> folder.toPath().relativize(p).toString()));
        for (Path file : files) {
            digest.update(folder.toPath().relativize(file).toString().replace('\\', '/').getBytes("UTF-8"));
            try (InputStream in = Files.newInputStream(file)) {
                final byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        final byte[] hash = digest.digest();
        final StringBuilder hex = new StringBuilder(HASH_PREFIX);
        for (int i = 0; i < HASH_PREFIX / 2; i++) {
            hex.append(Character.forDigit((hash[i] >> 4) & 0xF, 16));
            hex.append(Character.forDigit(hash[i] & 0xF, 16));
        }
        return hex.toString();
    }

    private static String bundleNameOf(File bundleFolder) {
        try {
            final BundleDescriptor descriptor = new ProjectFileService().loadBundleDescriptor(bundleFolder);
            if (descriptor.getName() != null && !descriptor.getName().isBlank()) {
                return descriptor.getName();
            }
        } catch (Exception unreadable) {
            // fall through to the folder name
        }
        return bundleFolder.getName();
    }

    private static void copyFolder(File source, File target) throws IOException {
        if (!target.mkdirs() && !target.isDirectory()) {
            throw new IOException("Could not create folder: " + target.getAbsolutePath());
        }
        final File[] entries = source.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            final File copy = new File(target, entry.getName());
            if (entry.isDirectory()) {
                copyFolder(entry, copy);
            } else {
                Files.copy(entry.toPath(), copy.toPath());
            }
        }
    }

    private static void deleteRecursively(File folder) throws IOException {
        final File[] entries = folder.listFiles();
        if (entries != null) {
            for (File entry : entries) {
                if (entry.isDirectory()) {
                    deleteRecursively(entry);
                } else if (!entry.delete()) {
                    throw new IOException("Could not delete: " + entry.getAbsolutePath());
                }
            }
        }
        if (!folder.delete()) {
            throw new IOException("Could not delete: " + folder.getAbsolutePath());
        }
    }
}
