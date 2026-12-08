/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.io.JsonNodeWriter;
import de.jare.jsoncasted.io.JsonParseException;
import de.jare.jsoncasted.io.JsonWriteException;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.jsoncasted.lang.JsonNode;
import static de.jare.jsoncasted.lang.JsonTerms.TERM_WOOD_PROVIDERS;
import de.jare.jsoncasted.model.JsonBuildException;
import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.ProjectFileService;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Executes the bundle clone (concept: docs/concepts/CONCEPT_ProjectView.md, section 5 - implementation plan
 * phase 6): a new sibling under the sibling convention (first free name), the folder copy carries
 * the descriptor whose {@code name} is rewritten to the new folder name. No ID remapping (Strategy
 * B, section 7): the Wood object IDs and provider synonyms stay exactly as they are.
 *
 * <p>
 * Two modes on the same machinery: <b>shallow</b> (default off) copies the folder plainly - the
 * files stay byte-identical, external {@code _woodProviders} references stay in place and keep
 * resolving to the original's files (the sibling convention preserves the relative structure).
 * <b>deep</b> relocations every external provider file into the clone folder and rewrites the
 * references to the copies - "clone = make independent". A failure rolls the partial copy back -
 * no half clone survives.
 * </p>
 *
 * <p>
 * One exception in both modes: the <b>main file is always deep copied</b> (concept section 5).
 * When the declared main lives outside the bundle folder, it is copied into the clone root in
 * shallow mode too, and the clone's descriptor {@code main} plus all references to it follow the
 * copy - a clone always owns its main JSON.
 * </p>
 *
 * @author Janusch Rentenatus
 */
public final class BundleCloner {

    private static final String PROVIDER_SYNONYM_KEY = "synonym";
    private static final String PROVIDER_FILENAME_KEY = "filename";
    private static final ProjectFileService PROJECT_SERVICE = new ProjectFileService();

    private BundleCloner() {
        // static helper - no instances
    }

    /**
     * Clones the bundle folder into its first free sibling (concept section 5).
     *
     * @param sourceFolder the bundle folder to clone, not null.
     * @param deep true for the deep mode (linked files copied into the clone, references
     * rewritten), false for the shallow mode (referenced in place).
     * @return the new bundle folder.
     * @throws IOException when the destination is taken, a file cannot be copied, the descriptor
     * cannot be rewritten or a deep relocation collides - the partial copy is rolled back.
     */
    public static File clone(File sourceFolder, boolean deep) throws IOException {
        return clone(sourceFolder, deep, null);
    }

    /**
     * Clones the bundle folder into the target sibling (concept section 5): the desired name as
     * typed, or the first free name of the sibling convention when null/blank.
     *
     * @param sourceFolder the bundle folder to clone, not null.
     * @param deep true for the deep mode (linked files copied into the clone, references
     * rewritten), false for the shallow mode (referenced in place).
     * @param desiredName the desired target folder name, or null/blank for the sibling convention.
     * @return the new bundle folder.
     * @throws IOException when the destination is taken, a file cannot be copied, the descriptor
     * cannot be rewritten or a deep relocation collides - the partial copy is rolled back.
     */
    public static File clone(File sourceFolder, boolean deep, String desiredName) throws IOException {
        Objects.requireNonNull(sourceFolder, "sourceFolder must not be null");
        if (!sourceFolder.isDirectory()) {
            throw new IOException("Not a bundle folder: " + sourceFolder.getAbsolutePath());
        }
        final BundleClonePlanner.ClonePlan plan = BundleClonePlanner.plan(sourceFolder, deep, desiredName);
        if (plan.isRefused()) {
            throw new IOException(plan.refusalReason());
        }
        final File target = plan.getTargetFolder();
        try {
            copyFolder(sourceFolder, target);
            // the main file is always deep copied, even in the shallow mode (concept section 5):
            // an external main moves into the clone root, the descriptor and references follow
            final File relocatedMain = relocateMainFile(sourceFolder, target);
            rewriteDescriptorName(target, relocatedMain);
            if (deep) {
                relocateExternalProviders(target, null);
            }
        } catch (IOException | RuntimeException e) {
            deleteRecursively(target);
            throw e;
        }
        return target;
    }

    /**
     * The plain folder copy of both modes - the descriptor travels with it (all its paths are
     * relative, still valid wherever the folder moves).
     */
    private static void copyFolder(File source, File target) throws IOException {
        if (!target.mkdir()) {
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

    /**
     * Relabel of the copied descriptor: {@code name} becomes the new folder name (concept section
     * 5), and when the main file was relocated, {@code main} becomes the local copy's name - the
     * clone always owns its main JSON.
     *
     * @param target the clone folder
     * @param relocatedMain the main file copy inside the clone, or null when the main stayed as it was
     */
    private static void rewriteDescriptorName(File target, File relocatedMain) throws IOException {
        try {
            final BundleDescriptor descriptor = PROJECT_SERVICE.loadBundleDescriptor(target);
            descriptor.setName(target.getName());
            if (relocatedMain != null) {
                descriptor.setMain(relocatedMain.getName());
            }
            PROJECT_SERVICE.saveBundleDescriptor(target, descriptor);
        } catch (JsonParseException | JsonWriteException | JsonBuildException e) {
            throw new IOException("The copied bundle descriptor could not be relabeled: "
                    + e.getMessage(), e);
        }
    }

    /**
     * The main file is always deep copied, in both modes (concept section 5): when the declared
     * main resolves outside the bundle folder, it is copied flat into the clone root and every
     * provider reference that pointed at the original main is rewritten to the copy. A main
     * inside the folder needs nothing - the plain folder copy carries it. A dangling main is the
     * validator's case and stays untouched.
     *
     * @param sourceFolder the original bundle folder
     * @param target the clone folder
     * @return the relocated main copy inside the clone, or null when nothing was relocated
     */
    private static File relocateMainFile(File sourceFolder, File target) throws IOException {
        final BundleDescriptor sourceDescriptor;
        try {
            sourceDescriptor = PROJECT_SERVICE.loadBundleDescriptor(sourceFolder);
        } catch (JsonParseException | JsonBuildException | RuntimeException e) {
            throw new IOException("The source bundle descriptor could not be read: "
                    + e.getMessage(), e);
        }
        final String main = sourceDescriptor.getMain();
        if (main == null || main.isBlank()) {
            return null; // no declared main - nothing to force
        }
        final File mainFile = new File(sourceFolder, main);
        if (isInside(sourceFolder, mainFile)) {
            return null; // inside the folder - the folder copy carries it already
        }
        if (!mainFile.isFile()) {
            return null; // dangling main - the validator's case, not the cloner's
        }
        final File relocated = new File(target, mainFile.getName());
        if (relocated.exists()) {
            throw new IOException("Main relocation collides: '" + mainFile.getName()
                    + "' already exists in the clone - rename one side first");
        }
        Files.copy(mainFile.toPath(), relocated.toPath());
        // provider references that pointed at the original main now point at the copy
        relocateExternalProviders(target, mainFile);
        return relocated;
    }

    /**
     * Relocates external {@code _woodProviders} files (resolved against the referencing JSON they
     * lie outside the clone folder) into the clone folder root - flat, under the plain name; the
     * reference is rewritten to the copied file. Deep mode passes {@code null} and relocates every
     * external file, so the clone is independent; the shallow mode passes the main file and
     * relocates only its references - the main is the one file that is always deep copied. A
     * relocating file colliding with an existing clone file refuses the whole clone (strict - no
     * silent overwrite); a dangling reference is left untouched (the validator's case).
     *
     * @param target the clone folder
     * @param onlyExternal when not null, only references to this external file are relocated
     */
    private static void relocateExternalProviders(File target, File onlyExternal) throws IOException {
        for (File json : jsonFilesUnder(target)) {
            final JsonNode root;
            try {
                root = parseRootOf(json);
            } catch (JsonParseException e) {
                throw new IOException("Could not parse " + json.getName()
                        + " of the clone for the deep relocation: " + e.getMessage(), e);
            }
            if (root == null) {
                continue;
            }
            boolean changed = false;
            for (JsonNode providerArray : findProviderArrays(root)) {
                for (JsonNode provider : arrayOf(providerArray)) {
                    changed |= relocateOneProvider(provider, json, target, onlyExternal);
                }
            }
            if (changed) {
                try {
                    JsonNodeWriter.write(root, json);
                } catch (JsonParseException e) {
                    throw new IOException("Could not rewrite " + json.getName()
                            + " of the clone: " + e.getMessage(), e);
                }
            }
        }
    }

    /**
     * One provider entry: external file copied flat into the clone root, {@code filename}
     * rewritten to the relative path of the copy.
     *
     * @return true when the referencing JSON changed.
     */
    private static boolean relocateOneProvider(JsonNode provider, File referencingJson, File target,
            File onlyExternal) throws IOException {
        final Map<String, JsonNode> members = provider.asObjectValues();
        if (members == null) {
            return false;
        }
        final JsonNode filenameNode = members.get(PROVIDER_FILENAME_KEY);
        final JsonNode synonymNode = members.get(PROVIDER_SYNONYM_KEY);
        if (filenameNode == null || synonymNode == null) {
            return false;
        }
        final String filename = filenameNode.asText();
        if (filename == null || filename.isBlank()) {
            return false;
        }
        final File referenced = new File(referencingJson.getParentFile(), filename);
        if (isInside(target, referenced)) {
            return false; // inside the clone already - the folder copy carries it
        }
        if (!referenced.isFile()) {
            return false; // dangling reference - the validator's case, not the cloner's
        }
        if (onlyExternal != null && !sameFile(referenced, onlyExternal)) {
            return false; // shallow mode: only the main file's references are relocated
        }
        final File relocated = new File(target, referenced.getName());
        if (onlyExternal != null) {
            // the main file itself was already copied by relocateMainFile - only the reference moves
            provider.put(PROVIDER_FILENAME_KEY,
                    JsonNode.stringNode(relativeReference(referencingJson, relocated)));
            return true;
        }
        if (relocated.exists()) {
            throw new IOException("Deep relocation collides: '" + referenced.getName()
                    + "' already exists in the clone - rename one side first");
        }
        Files.copy(referenced.toPath(), relocated.toPath());
        provider.put(PROVIDER_FILENAME_KEY,
                JsonNode.stringNode(relativeReference(referencingJson, relocated)));
        return true;
    }

    //
    // helpers - parsing, traversal, path math, rollback
    //

    private static JsonNode parseRootOf(File json) throws IOException, JsonParseException {
        final de.jare.jsoncasted.lang.JsonResource resource
                = JsonParserService.parse(json, JsonDebugLevel.SIMPLE);
        return resource != null ? resource.getRoot() : null;
    }

    private static List<File> jsonFilesUnder(File folder) {
        final List<File> files = new ArrayList<>();
        collectJsonFiles(folder, files);
        return files;
    }

    private static void collectJsonFiles(File folder, List<File> sink) {
        final File[] entries = folder.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            if (entry.isDirectory()) {
                collectJsonFiles(entry, sink);
            } else if (entry.getName().toLowerCase().endsWith(".json")) {
                sink.add(entry);
            }
        }
    }

    private static void findProviderArrays(JsonNode node, List<JsonNode> sink) {
        if (node == null) {
            return;
        }
        final Map<String, JsonNode> members = node.asObjectValues();
        if (members != null) {
            final JsonNode providers = members.get(TERM_WOOD_PROVIDERS);
            if (providers != null && providers.asArray() != null) {
                sink.add(providers);
            }
            for (JsonNode child : members.values()) {
                findProviderArrays(child, sink);
            }
            return;
        }
        for (JsonNode child : arrayOf(node)) {
            findProviderArrays(child, sink);
        }
    }

    private static List<JsonNode> findProviderArrays(JsonNode root) {
        final List<JsonNode> sink = new ArrayList<>();
        findProviderArrays(root, sink);
        return sink;
    }

    private static List<JsonNode> arrayOf(JsonNode node) {
        final List<JsonNode> empty = new ArrayList<>(0);
        if (node == null || node.asArray() == null) {
            return empty;
        }
        return node.asArray();
    }

    private static boolean isInside(File folder, File candidate) {
        final Path folderPath = folder.toPath().toAbsolutePath().normalize();
        return candidate.toPath().toAbsolutePath().normalize().startsWith(folderPath);
    }

    /**
     * Canonical file comparison, falling back to the absolute path when the canonical form
     * cannot be resolved.
     */
    private static boolean sameFile(File a, File b) {
        try {
            return a.getCanonicalFile().equals(b.getCanonicalFile());
        } catch (IOException e) {
            return a.getAbsoluteFile().equals(b.getAbsoluteFile());
        }
    }

    private static String relativeReference(File referencingJson, File referenced) {
        final Path from = referencingJson.getParentFile().toPath().toAbsolutePath().normalize();
        final Path to = referenced.toPath().toAbsolutePath().normalize();
        return from.relativize(to).toString().replace('\\', '/');
    }

    private static void deleteRecursively(File folder) {
        final File[] entries = folder.listFiles();
        if (entries != null) {
            for (File entry : entries) {
                deleteRecursively(entry);
            }
        }
        if (folder.exists()) {
            folder.delete();
        }
    }

}
