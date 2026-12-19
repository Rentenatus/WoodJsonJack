# Plan: Implementing Project Imports (Bundle Imports as Real Wiring)

**Branch:** `feature/project-imports` — **merged into develop** (merge `e359453`); this plan is complete (all phases done, see §2).
**Concept basis:** `docs/concepts/project-imports.md` (draft, decisions fixed in §0-§7).
**Rule:** step by step per phase — code, tests green, commit; then next phase. Check `git diff` before each commit.
**Build order (snapshot chain):** jc `mvn clean test` + `mvn install -DskipTests` → jce `mvn clean test` + `mvn install -DskipTests` → wjj `mvn clean test`. Register new test classes in `test_assets/jce_testng.xml` resp. `test_assets/wjj_testng.xml`.

---

## 0. Current State (verified against code)

- `BundleImport { bundle, path?, version? }` in jc `de.jare.jsoncasted.project` — Reactor/Dependency channels, still **no `item` field**.
- `BundleImportResolver.resolveImports(projectRoot, bundleFolder)` resolves channels (PATH → PROJECT_LOCAL → ISOLATED-FIND → REPOSITORY → UNRESOLVED) — currently **only displayed by the `BundleImportsDialog` (wjj)**, not read by any loader. Imports are view-only today.
- The wiring lane already exists in jc but is **not used** by wjj: `JsonBundle.open(mainFile, mainNamespace, providerNamespaceResolver, debug)` (JsonBundle.java:150), `JsonBundle.wire(importing, imported)` (JsonBundle.java:178), `JsonBundle.acquire(namespace, synonym, file, debug)` (JsonBundle.java:706). grep in wjj: no `wire(`/namespaced-open call.
- `EditBundle.open(mainFile)` (jce, EditBundle.java:63) uses the legacy lane (everything DEFAULT_NAMESPACE) and does not read `imports`.
- wjj opens bundles in two places: `ProjectSidebar.java:739` (`EditBundle.open(mainFile)`) and `JackMainActions.java:129`. `ProjectFileService` (jc) has `loadBundleDescriptor(bundleFolder)` / `getBundleDescriptorFile`; `BundleDescriptor` carries `name`, `main`, `files`, `imports`.
- Shallow/Mixed clone writes non-copied external items as file-relative `../` links (sibling convention), **no import**.

## 1. Goal

`imports` in `.woodbundle.json` becomes real wiring: when a bundle is opened in the project, imported bundles are resolved by their **name** (never an absolute path), their files are registered in their own namespaces and linked via `wire()`, so that `syn::id` links resolve across bundle boundaries. Unresolved stays soft (marker + dialog, never data loss, round-trip verbatim).

## 2. Phases (status: all implemented, branch feature/project-imports)

- Phase 1 (jc): done — commits c28c6fb + e0d76f0, jc 257/257 green.
- Phase 2 (jce): done — commit c597cc5, jce 287/287 green.
- Phase 3 (wjj): done — commit a859294, wjj green (incl. fix of the pre-existing ModelViewController regression).
- Phase 4 (wjj): done — commit fde2d77, wjj 290/290 green.
- Phase 5: docs + full regression (this commit).

-- Old section --

### Phase 1 — jc: Resolver interface + `item` + wiring overload
1. Extend `BundleImport` with `item` (optional, default = `main` of the target descriptor) — additive, old descriptors remain byte-identical loadable. Extend channel logic (`isReactor`/`isDependency`) with `item`; mixed forms remain a validator error.
2. New interface `de.jare.jsoncasted.project.BundleResolver` + `record ResolvedBundle(BundleImport entry, Channel channel, File bundleFolder, String problem)` per concept §3. Expose `Channel` from `BundleImportResolver` (public enum already exists today) and lift `BundleImportResolver` to the interface: `resolveImports` stays, additionally `resolveOne(projectRoot, entry)` public, so wjj can reuse the resolver.
3. `JsonBundle.open(File mainFile, BundleResolver resolver, JsonDebugLevel debug)` — new overload: reads the descriptor of the bundle folder (`ProjectFileService.loadBundleDescriptor`), resolves each import via the resolver, registers the files of the imported bundle via `acquire(importedNamespace, synonym, file, debug)` and calls `wire(bundleName, importedName)`. Unresolved: entry stays, lands as `UnresolvedLink(bundle, item, reason)` in the warnings/parse problems; loading is **not** blocked. Without a resolver (existing overload) behavior remains byte-identical.
4. Tests (jc, testng.xml entry): channel order, `item` resolution against `files`, unresolved soft, `syn::id` cross-namespace after `wire()`, ID collision across namespaces → error (never silent overwrite), round-trip `imports` verbatim.

### Phase 2 — jce: EditBundle with resolver
1. `EditBundle.open(File mainFile, BundleResolver resolver)` — first parses via the wiring lane (phase 1), then converts as today; `resolveLink(qualifiedLink)` (EditBundle.java:317) resolves cross-namespace via the wired structure. Unresolved imports → warnings of the EditBundle, dangling `_woodLink` → warning, not an error.
2. Tests (jce, jce_testng.xml): cross-bundle `resolveLink` on `syn::id`, unresolved link stays dangling with warning, session without resolver unchanged.

### Phase 3 — wjj: ProjectBundleResolver + project open + dialog
1. `ProjectBundleResolver implements BundleResolver` in wjj (`de.jare.tree.ui.project`): `findBundleByName` scans the live `json` partitions of the project (reuse/export logic from `BundleImportResolver.findProjectLocalBundle`); `resolve(entry)` applies the channel order and materializes REPOSITORY/ISOLATED exactly once, frozen, into `.wood/cache/<name>/<version>/`. The bundle only sees the interface, never the ProjectDocument.
2. Wire opening from the project with a resolver: `ProjectSidebar.java:739` and `JackMainActions.java:129` call the new overload with `ProjectBundleResolver(projectRoot)`. Standalone opening (without a project) stays without a resolver.
3. Switch `BundleImportsDialog` from local `resolveImports` display to the resolver; UNRESOLVED with guidance + marker at the affected spot; re-resolution on project refresh (bundle appears) without restart.
4. Tests (wjj, wjj_testng.xml): extend fixture `sandbox/project001` with a second bundle + `imports` entry; test: project open wires cross-bundle link, unresolved stays marker, re-resolution after refresh.

### Phase 4 — wjj: Clone and rename integration
1. Shallow/Mixed clone: external items belonging to a foreign bundle are written as an `imports` entry (bundle name of the original, optionally `item`) in the clone descriptor — **exclusively import, no `../` fallback** (open point 1, concept §8.1). Loose external files (no own bundle) remain file-relative.
2. Bundle rename in the project: update `bundle` fields of all importers project-wide (descriptor scan), duplicator takes over import entries, reroll treats unresolved like ISOLATED.
3. Tests: clone writes import instead of `../`, rename rewires importers, round-trip unresolved verbatim.

### Phase 5 — Docs + regression
1. `project-imports.md` status "draft" → "implemented (v1)", note §8 open points with decision. Extend `json-bundle.md` (provider/namespaces) with the import wiring.
2. Full regression: jc → jce install → wjj tests green; `git diff` before each commit.

## 3. Open Points — Decision for v1 (proposal, fixed in the plan)

1. Shallow clone: **exclusively import**, no file-relative fallback provider for bundle-foreign items.
2. `item` links to non-main files: **allowed in v1**, default `main`.
3. Unresolved UX: **marker + dialog, no ghost node** in the tree.
4. Import of an ISOLATED bundle: **FIND-only** (as today), never bind live.

## 4. Risks

- **Snapshot chain:** jc/jce changes must be installed before wjj tests (`mvn install -DskipTests`), otherwise wjj builds against the old state.
- **ID collisions across merged namespaces:** `wire()` hard-refuses the merge (concept §2) — on the UI side the reroll flow must be offered as a remedy, otherwise a "broken" bundle after clone.
- **Cyclic imports:** no transitive resolution (concept §5) — A imports B, B imports A is allowed but does not resolve recursively; dependency-cycle detection applies as today.
- **Repaint/refresh:** re-resolution on project refresh must not invalidate open sessions — analogous to `JsonBundle.acquire` reuseChecked (warn + keep).
