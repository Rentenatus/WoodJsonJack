/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.project.BundleImport;
import de.jare.jsoncasted.project.BundleImportResolver;
import de.jare.jsoncasted.project.BundleResolver;
import de.jare.jsoncasted.project.ResolvedBundle;
import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The project's implementation of the {@link BundleResolver} interface (concept
 * docs/concepts/CONCEPT_ProjectImports.md, section 3 - dependency inversion): the bundle gets
 * officially only this interface, never the project document in all its glory. The identity of a
 * link is the bundle NAME; this resolver turns the name into the physical bundle folder at
 * runtime - the binding resolution order (PATH, PROJECT_LOCAL, ISOLATED-find, REPOSITORY,
 * UNRESOLVED) lives in jsonCasted's {@link BundleImportResolver}, this class binds it to the open
 * project root and its repository.
 *
 * @author Janusch Rentenatus
 */
public class ProjectBundleResolver implements BundleResolver {

    private final File projectRoot;
    private final BundleImportResolver engine;
    private final BundleResolver delegate;

    /**
     * A resolver over the open project and the default user repository
     * ({@code ~/.wood/repository}).
     *
     * @param projectRoot the folder that contains .wood/project.json, not null.
     */
    public ProjectBundleResolver(File projectRoot) {
        this(projectRoot, new File(System.getProperty("user.home"),
                BundleImportResolver.DEFAULT_REPOSITORY));
    }

    /**
     * A resolver over the open project and an explicit repository root (tests, tools).
     *
     * @param projectRoot the folder that contains .wood/project.json, not null.
     * @param repositoryRoot the local bundle repository root, not null.
     */
    public ProjectBundleResolver(File projectRoot, File repositoryRoot) {
        this.projectRoot = Objects.requireNonNull(projectRoot, "projectRoot must not be null");
        this.engine = new BundleImportResolver(repositoryRoot);
        this.delegate = engine.forProject(projectRoot);
    }

    @Override
    public ResolvedBundle resolve(BundleImport entry) {
        return delegate.resolve(entry);
    }

    @Override
    public Optional<File> findBundleByName(String name) {
        return delegate.findBundleByName(name);
    }

    /**
     * @return the project root this resolver is bound to, not null.
     */
    public File getProjectRoot() {
        return projectRoot;
    }

    /**
     * The project-wide version conflict scan (binding rule: two versions of one imported bundle
     * in one project are refused with a clear message).
     *
     * @return the refusal lines, empty when clean.
     */
    public List<String> findVersionConflicts() {
        return engine.findVersionConflicts(projectRoot);
    }
}
