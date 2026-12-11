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
import static de.jare.jsoncasted.lang.JsonTerms.TERM_WOOD_LINK;
import static de.jare.jsoncasted.lang.JsonTerms.TERM_WOOD_PROVIDERS;
import de.jare.jsoncasted.model.JsonBuildException;
import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.BundleImport;
import de.jare.jsoncasted.project.ProjectFileService;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
 * <p>
 * The <b>mixed mode</b> ({@link #cloneMixed}) lets the caller choose per external item: the chosen
 * files are relocated with an optional new name, the rest stay referenced in place.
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
     * @param deep true for the deep mode (all external linked files copied into the clone,
     * references rewritten), false for the shallow mode (only the main file is copied, all other
     * links stay in place).
     * @param desiredName the desired target folder name, or null/blank for the sibling convention.
     * @return the new bundle folder.
     * @throws IOException when the destination is taken, a file cannot be copied, the descriptor
     * cannot be rewritten or a relocation collides - the partial copy is rolled back.
     */
    public static File clone(File sourceFolder, boolean deep, String desiredName) throws IOException {
        return cloneInternal(sourceFolder, desiredName, deep, null, Collections.emptyMap());
    }

    /**
     * The mixed mode (concept section 5): the caller chose per external item whether it is deep
     * copied into the clone (with an optional new plain name) or stays referenced in place. The
     * main file is always deep copied - when it is external it must be a key of the map.
     *
     * @param sourceFolder the bundle folder to clone, not null.
     * @param desiredName the desired target folder name, or null/blank for the sibling convention.
     * @param deepRelocations external file -> new plain name in the clone (null/blank value keeps
     * the plain name); the external main, when present, must be contained.
     * @return the new bundle folder.
     * @throws IOException when the destination is taken, a file cannot be copied, the descriptor
     * cannot be rewritten or a relocation collides - the partial copy is rolled back.
     */
    public static File cloneMixed(File sourceFolder, String desiredName, Map<File, String> deepRelocations)
            throws IOException {
        Objects.requireNonNull(deepRelocations, "deepRelocations must not be null");
        final Set<File> only = new HashSet<>();
        final Map<File, String> names = new HashMap<>();
        for (Map.Entry<File, String> e : deepRelocations.entrySet()) {
            final File key = canonical(e.getKey());
            only.add(key);
            names.put(key, e.getValue() == null || e.getValue().isBlank()
                    ? e.getKey().getName() : e.getValue().trim());
        }
        return cloneInternal(sourceFolder, desiredName, false, only, names);
    }

    /**
     * The clone core of all modes: folder copy, main relocation (always, when external), descriptor
     * relabel, then the provider relocation pass - all external files in deep mode (only == null),
     * only the chosen ones otherwise (the main is always added to the chosen set).
     */
    private static File cloneInternal(File sourceFolder, String desiredName, boolean deep,
            Set<File> only, Map<File, String> names) throws IOException {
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
            // the main file is always deep copied, in every mode (concept section 5): an external
            // main moves into the clone root, the descriptor and references follow
            final File mainFile = externalMainFile(sourceFolder);
            final String mainNewName = mainFile != null ? names.get(canonical(mainFile)) : null;
            final File relocatedMain = relocateMainFile(mainFile, target, mainNewName);
            rewriteDescriptorName(target, relocatedMain);
            final Set<File> effectiveOnly;
            if (deep) {
                effectiveOnly = null; // deep relocates every external provider
            } else {
                effectiveOnly = only == null ? new HashSet<>() : new HashSet<>(only);
                if (mainFile != null) {
                    effectiveOnly.add(canonical(mainFile)); // the main always moves
                }
            }
            relocateExternalProviders(target, effectiveOnly, names, mainFile != null ? canonical(mainFile) : null);
            if (!deep) {
                // shallow/mixed: bundle-owned externals become imports (CONCEPT_ProjectImports §6),
                // after the chosen files were relocated into the clone
                convertExternalBundleProvidersToImports(target);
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
     * The external main file of a bundle, when the declared {@code main} resolves outside the
     * bundle folder and exists there. A main inside the folder needs no relocation - the plain
     * folder copy carries it; a dangling main is the validator's case and yields null.
     *
     * @return the external main file, or null
     */
    static File externalMainFile(File sourceFolder) throws IOException {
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
        if (isInside(sourceFolder, mainFile) || !mainFile.isFile()) {
            return null;
        }
        return mainFile;
    }

    /**
     * The distinct external {@code _woodProviders} files of a bundle (resolved against the
     * referencing JSON, lying outside the bundle folder), each mapped to the synonym of its first
     * reference. Used by the mixed clone dialog to list the items.
     *
     * @return external file -> synonym, in first-seen order
     */
    static Map<File, String> externalProviderEntries(File bundleFolder) throws IOException {
        final Map<File, String> out = new LinkedHashMap<>();
        for (File json : jsonFilesUnder(bundleFolder)) {
            final JsonNode root;
            try {
                root = parseRootOf(json);
            } catch (JsonParseException e) {
                throw new IOException("Could not parse " + json.getName() + ": " + e.getMessage(), e);
            }
            if (root == null) {
                continue;
            }
            for (JsonNode providerArray : findProviderArrays(root)) {
                for (JsonNode provider : arrayOf(providerArray)) {
                    final Map<String, JsonNode> members = provider.asObjectValues();
                    if (members == null) {
                        continue;
                    }
                    final JsonNode filenameNode = members.get(PROVIDER_FILENAME_KEY);
                    final JsonNode synonymNode = members.get(PROVIDER_SYNONYM_KEY);
                    if (filenameNode == null || synonymNode == null) {
                        continue;
                    }
                    final String filename = filenameNode.asText();
                    if (filename == null || filename.isBlank()) {
                        continue;
                    }
                    final File referenced = new File(json.getParentFile(), filename);
                    if (isInside(bundleFolder, referenced) || !referenced.isFile()) {
                        continue;
                    }
                    out.putIfAbsent(canonical(referenced), synonymNode.asText());
                }
            }
        }
        return out;
    }

    /**
     * The main file is always deep copied, in every mode (concept section 5): the external main is
     * copied flat into the clone root under the new plain name (or its own when none given).
     *
     * @param mainFile the external main file, or null when there is none
     * @param target the clone folder
     * @param mainNewName the new plain name in the clone, or null/blank to keep the plain name
     * @return the relocated main copy inside the clone, or null when nothing was relocated
     */
    private static File relocateMainFile(File mainFile, File target, String mainNewName) throws IOException {
        if (mainFile == null) {
            return null; // inside the folder (the folder copy carries it) or dangling
        }
        final String plain = mainNewName == null || mainNewName.isBlank()
                ? mainFile.getName() : mainNewName.trim();
        final File relocated = new File(target, plain);
        if (relocated.exists()) {
            throw new IOException("Main relocation collides: '" + plain
                    + "' already exists in the clone - rename one side first");
        }
        Files.copy(mainFile.toPath(), relocated.toPath());
        return relocated;
    }

    /**
     * Relocates external {@code _woodProviders} files (resolved against the referencing JSON they
     * lie outside the clone folder) into the clone folder root - flat, under the new plain name;
     * the reference is rewritten to the copied file. Deep mode passes {@code only == null} and
     * relocates every external file, so the clone is independent; shallow and mixed pass the
     * chosen set (the main is always in it). The main file itself was already copied by
     * {@link #relocateMainFile} - its references only move, no second copy. A relocating file
     * colliding with an existing clone file refuses the whole clone (strict - no silent
     * overwrite); a dangling reference is left untouched (the validator's case).
     *
     * @param target the clone folder
     * @param only when not null, only references to these external files are relocated
     * @param names external file (canonical) -> new plain name in the clone
     * @param mainKey the canonical main file, or null - its copy already sits in the clone
     */
    private static void relocateExternalProviders(File target, Set<File> only, Map<File, String> names,
            File mainKey) throws IOException {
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
                    changed |= relocateOneProvider(provider, json, target, only, names, mainKey);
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
            Set<File> only, Map<File, String> names, File mainKey) throws IOException {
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
        final File key = canonical(referenced);
        if (only != null && !only.contains(key)) {
            return false; // not chosen for the deep copy - stays referenced in place
        }
        final String plain = names.getOrDefault(key, referenced.getName());
        final File relocated = new File(target, plain);
        if (mainKey == null || !key.equals(mainKey)) {
            // the main file itself was already copied by relocateMainFile - only its references move
            if (relocated.exists()) {
                throw new IOException("Deep relocation collides: '" + plain
                        + "' already exists in the clone - rename one side first");
            }
            Files.copy(referenced.toPath(), relocated.toPath());
        }
        provider.put(PROVIDER_FILENAME_KEY,
                JsonNode.stringNode(relativeReference(referencingJson, relocated)));
        return true;
    }

    //
    /**
     * Shallow mode, bundle-owned externals (concept CONCEPT_ProjectImports.md section 6): an
     * external {@code _woodProviders} file that lives inside ANOTHER bundle is not kept as a
     * file-relative {@code ../} reference - the clone's descriptor gets an {@code imports} entry
     * (bundle name of the original, {@code item} when it is not that bundle's main) instead, the
     * provider entry leaves the copied file, and every {@code _woodLink} with the old synonym is
     * rewritten to the import synonym ({@code bundleName::id}, or {@code itemBase::id}). Loose
     * external files (no enclosing bundle) stay file-relative. A synonym that would be rewritten
     * while still owned by a remaining local provider entry refuses the whole clone (rollback) -
     * ambiguous wiring is never written silently.
     */
    private static void convertExternalBundleProvidersToImports(File target) throws IOException {
        final BundleDescriptor cloneDescriptor;
        try {
            cloneDescriptor = PROJECT_SERVICE.loadBundleDescriptor(target);
        } catch (JsonParseException | JsonBuildException e) {
            throw new IOException("The copied bundle descriptor cannot be read: " + e.getMessage(), e);
        }
        boolean descriptorChanged = false;
        for (File json : jsonFilesUnder(target)) {
            if (json.equals(PROJECT_SERVICE.getBundleDescriptorFile(target))) {
                continue; // the descriptor itself declares no providers
            }
            final JsonNode root;
            try {
                root = parseRootOf(json);
            } catch (JsonParseException e) {
                throw new IOException("Could not parse " + json.getName()
                        + " of the clone for the import conversion: " + e.getMessage(), e);
            }
            if (root == null) {
                continue;
            }
            boolean changed = false;
            for (JsonNode providerArray : findProviderArrays(root)) {
                final List<JsonNode> providers = providerArray.asArray();
                if (providers == null) {
                    continue;
                }
                final List<JsonNode> toRemove = new ArrayList<>();
                final Map<String, String> linkRewrite = new LinkedHashMap<>();
                for (JsonNode provider : new ArrayList<>(providers)) {
                    final Map<String, JsonNode> members = provider.asObjectValues();
                    if (members == null) {
                        continue;
                    }
                    final JsonNode filenameNode = members.get(PROVIDER_FILENAME_KEY);
                    final JsonNode synonymNode = members.get(PROVIDER_SYNONYM_KEY);
                    if (filenameNode == null || synonymNode == null || filenameNode.asText() == null
                            || synonymNode.asText() == null) {
                        continue;
                    }
                    final String filename = filenameNode.asText();
                    final String synonym = synonymNode.asText();
                    final File referenced = new File(json.getParentFile(), filename);
                    if (isInside(target, referenced) || !referenced.isFile()) {
                        continue; // internal already, or dangling - the validator's case
                    }
                    final File enclosing = PROJECT_SERVICE.findEnclosingBundleFolder(referenced);
                    if (enclosing == null || isInside(target, enclosing) || enclosing.equals(target)
                            || isAncestorOf(enclosing, target)) {
                        continue; // loose file (no own bundle) stays file-relative
                    }
                    final BundleDescriptor foreign;
                    try {
                        foreign = PROJECT_SERVICE.loadBundleDescriptor(enclosing);
                    } catch (Exception unreadable) {
                        continue; // unreadable foreign descriptor - leave the reference, the resolver reports it
                    }
                    final String foreignName = foreign.getName() != null && !foreign.getName().isBlank()
                            ? foreign.getName() : enclosing.getName();
                    final String relItem = relativeNameOf(enclosing, referenced);
                    if (!foreign.hasFile(relItem)) {
                        continue; // not a declared file of the foreign bundle - stays file-relative
                    }
                    final String item = relItem.equals(foreign.getMain()) ? null : relItem;
                    final String importSynonym = item != null ? baseNameOf(item) : foreignName;
                    boolean known = false;
                    for (BundleImport existing : cloneDescriptor.getImports()) {
                        if (Objects.equals(existing.getBundle(), foreignName)
                                && Objects.equals(existing.getItem(), item)) {
                            known = true;
                            break;
                        }
                    }
                    if (!known) {
                        cloneDescriptor.getImports().add(new BundleImport(foreignName, item, null, null));
                        descriptorChanged = true;
                    }
                    toRemove.add(provider);
                    linkRewrite.put(synonym, importSynonym);
                    changed = true;
                }
                if (toRemove.isEmpty()) {
                    continue;
                }
                // ambiguity guard: a rewritten synonym must not stay owned by a remaining entry
                for (JsonNode remaining : providers) {
                    if (toRemove.contains(remaining)) {
                        continue;
                    }
                    final Map<String, JsonNode> members = remaining.asObjectValues();
                    final JsonNode syn = members != null ? members.get(PROVIDER_SYNONYM_KEY) : null;
                    if (syn != null && linkRewrite.containsKey(syn.asText())) {
                        throw new IOException("Import conversion of the clone is ambiguous: synonym '"
                                + syn.asText() + "' is both imported and locally owned - rename one side first");
                    }
                }
                providers.removeAll(toRemove);
                rewriteWoodLinks(root, linkRewrite);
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
        if (descriptorChanged) {
            try {
                PROJECT_SERVICE.saveBundleDescriptor(target, cloneDescriptor);
            } catch (JsonParseException | JsonWriteException e) {
                throw new IOException("The clone descriptor could not be written with its imports: "
                        + e.getMessage(), e);
            }
        }
    }

    /**
     * Rewrites every {@code _woodLink} value {@code oldSynonym::id} to {@code newSynonym::id}
     * throughout the tree (the import conversion's link side).
     */
    private static void rewriteWoodLinks(JsonNode node, Map<String, String> linkRewrite) {
        if (node == null) {
            return;
        }
        final Map<String, JsonNode> members = node.asObjectValues();
        if (members != null) {
            final JsonNode link = members.get(TERM_WOOD_LINK);
            if (link != null && link.asText() != null) {
                final String value = link.asText();
                final int cut = value.indexOf("::");
                if (cut > 0 && linkRewrite.containsKey(value.substring(0, cut))) {
                    node.put(TERM_WOOD_LINK,
                            JsonNode.stringNode(linkRewrite.get(value.substring(0, cut))
                                    + value.substring(cut)));
                }
            }
            for (JsonNode child : members.values()) {
                rewriteWoodLinks(child, linkRewrite);
            }
            return;
        }
        for (JsonNode child : arrayOf(node)) {
            rewriteWoodLinks(child, linkRewrite);
        }
    }

    private static String relativeNameOf(File folder, File file) {
        final Path base = folder.toPath().toAbsolutePath().normalize();
        final Path path = file.toPath().toAbsolutePath().normalize();
        return base.relativize(path).toString().replace('\\', '/');
    }

    private static boolean isAncestorOf(File candidate, File folder) {
        File f = folder.getParentFile();
        while (f != null) {
            if (f.equals(candidate)) {
                return true;
            }
            f = f.getParentFile();
        }
        return false;
    }

    private static String baseNameOf(String fileName) {
        final int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    //
    // helpers - parsing, traversal, path math, rollback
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
     * Canonical file form, falling back to the absolute path when the canonical form cannot be
     * resolved - used as the key for the relocation sets and name maps.
     */
    private static File canonical(File file) {
        try {
            return file.getCanonicalFile();
        } catch (IOException e) {
            return file.getAbsoluteFile();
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
