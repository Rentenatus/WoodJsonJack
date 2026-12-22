# Concept: Project Imports — linking via bundle names (imports in .woodbundle.json)

**Status:** implemented (v1) and merged to `develop` (merge `e359453` from `feature/project-imports`, plus `feature/bundle-duplicate-dialog` in `ae961a4`) — see `docs/working/plan-project-imports.md` (phases 1-5 done). Implemented: `BundleResolver`/`ResolvedBundle` + `BundleImport.item` (jc), `JsonBundle.open(mainFile, resolver, debug)` with wiring (jc), `EditBundle.open(mainFile, resolver)` (jce), `ProjectBundleResolver` + opening via project + dialog (wjj), shallow clone writes `imports` instead of `../` + `ProjectImportsMaintenance.rewriteImporterNames` (wjj), re-open semantics (§9), bundle BAK stands as ISOLATED (§10), clone dialog deep/shallow/mixed + rename + copy-as-path/show-in-explorer. Note: the file was lost in the develop merge 6432c0c and restored from 9dab0f1.
**Scope:** jsonCasted (loader + resolver interface + import object), jsonCasted_edit (EditBundle), WoodJsonJack (project implementation of the resolver, imports dialog, clone).
**Builds on:** `project-view.md` §5 (clone), §6 (imports: Maven analogy), cross-bundle sharing decision (name-based, no bundle-qualified link syntax in v1); `json-bundle.md` (provider/namespaces, strategy B).
**See also:** jc `docs/concepts/dependent-models.md` — model imports (`JsonModelDescriptor.imports`) as the analogon to bundle imports; PUBLIC export of a model corresponds to bundle export at file level.

**Decisions (fixed):**

1. **File → file across bundle boundaries is dropped without replacement.** Cross-bundle linking happens exclusively via the `imports` field in the bundle structure file `.woodbundle.json`. `_woodProviders[].filename` stays file-relative and local (same bundle or loose file without own bundle) — there is no `bundle` field in the provider entry. In a single JSON file a foreign-bundle reference is conceptually not intended.
2. **The project provides a `BundleResolver` interface. The bundle is officially injected only with this resolver, not the project in all its glory** (dependency inversion: the loader depends only on the interface, not on the project document).
3. **The `imports` entry is a structured object with its own class** (extension of `BundleImport`): `{ "bundle": "base", "item": "x.json"?, "path": "../base"?, "version": "1.2"? }` — `bundle` is the identity of the link, `item` the resource inside the imported bundle (default: its `main`), `path`/`version` determine the channel. This guarantees structured resolution of the import, not via loose string fields.

---

## 1. Starting point (current state)

- `BundleImport { bundle, path?, version? }` exists as a structured object (`WoodProjectDefinition`: `imports` as a list of `BundleImport`), channels: reactor (`path`) vs. dependency (`version`) vs. name-only.
- `BundleImportResolver.resolveImports(projectRoot, bundleFolder)` resolves the channels (PATH → PROJECT_LOCAL → ISOLATED-last-resort → REPOSITORY → UNRESOLVED) — but is **only displayed by the `BundleImportsDialog` (wjj)**. The loader (`JsonBundle.open`, `EditBundle.open`, `WoodProxyResolver`) never reads `getImports()`: imports are **view-only** today, the namespace wiring into the project is missing.
- Shallow/mixed clone keeps non-copied external items as file-relative `../` links to the original files (sibling convention); **no import** is written into the clone descriptor.
- `_woodLink` is `synonym::id`; providers are declared locally per file. Same synonym at another file of the same namespace → conflict (strategy B); across bundle boundaries allowed.

## 2. Link model

- **Identity is the bundle name, never an absolute path.** In committed files only the name stands; the physical location is resolved by the project at runtime via the `BundleResolver`.
- **Bundle level only:** `imports` in `.woodbundle.json` is the only cross-bundle means. `syn::id` remains the link syntax inside the combined namespace; without a declared import there is no cross-bundle resolution.
- **Namespace merge:** the import attaches the namespace of the imported bundle to the resolution scope of the asking bundle. The merge point remains `JsonBundle.mergeIntoMain` / `WoodProxyResolver.mergeLinkingSets` — `syn::id` collision across the merged namespaces refuses the merge (remedy: reroll, never silent overwrite).

## 3. BundleResolver — the interface (new, in jsonCasted)

```java
public interface BundleResolver {
    /** Resolves one import entry; returns channel + bundle folder or unresolved with guidance. */
    ResolvedBundle resolve(BundleImport entry);
    /** Project-local name lookup in the live json partitions. */
    Optional<File> findBundleByName(String name);
}

record ResolvedBundle(BundleImport entry, Channel channel, File bundleFolder, String problem) {}
```

- `JsonBundle.open(File mainFile, BundleResolver resolver)` as a new overload; without a resolver the bundle behaves as today (all imports UNRESOLVED, loading not blocked) — standalone use remains possible.
- Implementation `ProjectBundleResolver` lives in wjj on the project document (`ProjectDocument`): `findBundleByName` scans the live `json` partitions; `resolve` applies the channel order and materializes repository/ISOLATED imports exactly once into `.wood/cache/<name>/<version>/` (deep copy, frozen).
- The bundle sees only `BundleResolver` — not `ProjectDocument`, not partitions, not project filesystem details.

## 4. The import object (own structure)

`BundleImport` is extended with `item` and remains the one structured source per import:

| Field | Mandatory | Meaning |
|---|---|---|
| `bundle` | yes | identity of the link — bundle name (descriptor `name`), never a path |
| `item` | no | resource inside the imported bundle (file from its descriptor `files`); default: `main` |
| `key` | no | **link namespace alias** (implemented): the imported bundle answers to `key::id` instead of `bundleName::id`; default: the bundle name. Stabilizes links across renames and allows importing the same bundle name twice (e.g. two versions) side by side under different keys. Applies to every consumer of the import: data namespace wiring (`JsonBundle.wireImports`), generator partitions (`GeneratorSets.loadForBundle` registers fragments as `key::id`), model references. The Wood-ID collision rule across wired namespaces is unchanged (RerollID remedy) |
| `path` | no | reactor hint, project-relative; only valid if the resolved folder is really named `bundle` (mismatch = conflict error) |
| `version` | no | repository pin; materializes a frozen copy from `~/.wood/repository` or the project cache |

Channel rule (unchanged, now with `item`/`key`): `key` is orthogonal to the channel — it names the namespace, the channel names the folder. `version` set → DEPENDENCY; else `path` set → REACTOR; else name-only → PROJECT_LOCAL. Exactly one channel, a validator reports mixed forms. Resolution of `item` against the `files` of the target descriptor; unknown `item` → UNRESOLVED with guidance.

## 5. Resolution order (binding)

1. **PROJECT_LOCAL**: find the name in a live `json` partition → bundle folder, resolve `item` inside it.
2. **PATH**: resolve the reactor hint project-relative, check the name against the descriptor.
3. **REPOSITORY**: `version` pin → materialize the cache stand (once, frozen).
4. **ISOLATED**: last resort, FIND only, materialized into the cache — never live (phase-9 rule).
5. **UNRESOLVED**: name not in the project → entry stays, marked, see §6.

No transitive resolution: the imports of the imported bundle are its own wiring.

## 6. Unresolved policy — "never destroy anything"

Unresolved must never hard-fail or cost data in any lifecycle:

- **Load:** unresolved imports/items are skipped and placed as `UnresolvedLink(bundle, item, reason)` into parse problems/validation markers; the rest of the bundle loads normally. `_woodLink`s to unresolved synonyms stay dangling → warning, not error.
- **Display:** `BundleImportsDialog` shows UNRESOLVED with guidance; additionally markers at the affected spot. Re-resolution on project refresh (bundle appears) — no restart.
- **Save:** round-trip verbatim (the phase-8a rule for `_woodProviders` applies analogously to `imports`): unresolved entries are never dropped or rewritten.
- **Clone (shallow/mixed):** external items belonging to a foreign bundle are written as an `imports` entry (bundle name of the original, optionally `item`) into the clone descriptor — instead of a `../` path. Loose external files (no own bundle) stay file-relative. Deep copies as before.
- **Rename/Duplicate/Reroll:** a bundle rename in the project updates the `bundle` fields of all importers (project-wide descriptor scan); the duplicator preserves import entries; reroll treats unresolved like ISOLATED — outside the identity world.
- **Diff/Model-View:** unresolved links are purely a view matter; diff against disk remains unrestricted.

## 7. Migration & compatibility

- The existing `filename` form of providers (incl. `../`) remains fully valid — no migration; the `bundle` level is additive.
- Old bundles without `imports`: loadable byte-identical (strategy B).

## 8. Open points — decided in v1 (implemented)

1. Shallow clone with bundle-affine external items: **import only**, no file-relative fallback provider (otherwise double wiring). Loose external files (no own bundle) stay file-relative.
2. `item` links to non-main files: **allowed in v1**, default `main`. Import synonym: bundle name for the main, file base name for items.
3. Unresolved UX: **warning + dialog, no ghost node** — unresolved imports land as warnings on open (fastLog) and in the `BundleImportsDialog` with guidance; re-resolution every time the dialog is shown.
4. Import of an ISOLATED bundle: **FIND-only** (as today) — materialized once into `.wood/cache`, never bound live.

---

## 9. Re-open semantics — an open file is never opened twice (implemented, wjj 8037399)

The import concept makes double copies dangerous: a second, freshly parsed EditTree of the same file would be its own world — its links would not participate in the import wiring of the open session. Therefore:

- **Double-click / "Open" in the project tree** (`ProjectSidebar.openNode`, FILE and BUNDLE main): if the file is already open in a tab, **only that tab is selected and shown** (`WoodWindow.selectOpenTab`, canonical path identity via `WoodWindow.findByFile`). Nothing is re-parsed.
- **Explicit open** (File→Open JSON / Bundle→Open Bundle, `JackMainActions.loadJsonFile`/`loadJsonBundle`): if the file is already open, a **warning** appears that the copy is opened as **ISOLATED** — legacy lane without `BundleResolver`, read-only, does not participate in the import system. The explicit re-open remains possible (deliberate second view) but is clearly marked.
- **Deps navigation** (`BundleSessionController.openProviderTree`): selects the open tab without warning — navigation must not warn.

ISOLATED is thus the uniform semantics for "second, unwired view of a file": the deliberate duplicate copy on open as well as the persistent stands from §10/§11.

## 10. Bundle BAK stands as ISOLATED (implemented v1, wjj feature/project-imports)

Implemented: `BundleBakStore` (snapshot = self-contained deep copy to `.wood/bak/<bundle>/<contentHash>/`, stand name IS the content hash → dedup for free, pruning to newest 20 via `DEFAULT_KEEP`), popup on the bundle ("Snapshot (BAK) now", "BAK stands..." with `BundleBakDialog`: list + "Open as ISOLATED"), isolated open via `JackMainActions.loadJsonBundleIsolated` (legacy lane without resolver, read-only — the stand does not participate in the import wiring). Diff against the working tree via the existing diff mode of the open tabs.

Original analysis (still valid):

**Goal:** store bundles as backup stands to be able to look up the earlier stand as ISOLATED during error development.

**Existing anchors:** `PartitionType.ISOLATED` (view-only, read-only, FIND-only, never live-wired — `BundleImportResolver`), `.wood/cache/<name>/<version>/` (frozen stands, materialize-once), `.wood/tmp/base/` (`BaseSnapshotFiles` — today per *file* content-hash-based, pruning max 200 files / 7 days).

**Proposal:** bundle level analogously: complete bundle (descriptor + files) deep-copied to `.wood/bak/<bundleName>/<timestamp|contenthash>/`, mounted as a temporary ISOLATED partition (in-memory into the ProjectDocument, not persisted). Open read-only, diff against working tree via the existing diff view (BAK as theirs side).

**Rules:** a BAK stand must be self-contained (deep copy like `.wood/cache`), otherwise internal `syn::id` links dangle — ISOLATED never binds live, so the stand must be resolvable on its own. Pruning analogous to `MAX_BASE_FILES` (last N stands per bundle), duplicate detection via content hash of the folder.

**Open:** trigger (on save / on validation error / manual "Snapshot now"), UI (BAK list in the bundle popup: "Open as ISOLATED", "Diff against BAK").

## 11. Outlook (analysis, not implemented): ISOLATED from older git commits

**Goal:** look up stands from the git history as ISOLATED once the editor is connected to git.

**Proposal:** same frozen-stand rail as `.wood/cache`: `git show <commit>:<path>` materializes to `.wood/git/<commit-short>/<relpath>/`, mounted as ISOLATED partition — read-only, FIND-only, no wiring. Separation: working tree = live json partition, git stands = ISOLATED. Diff git stand ↔ working tree via the existing diff view.

**Prerequisite:** read-only git adapter (libgit2/jgit or `git` CLI with only `show`/`ls-tree` — never write operations). **Accepted v1 risk:** path mapping on renames (git follows history, we don't) — the diff shows the deviation.

---

## 12. Side finding (analysis 2026-12-12, not implemented): external model vs. our builders — multi-level

**Trigger:** with external `imports` there is the risk that the imported bundle runs a different model than we do. Question: must imported objects be added to our LinkingSet with the builders of the *external* model and later deserialized with our model? Must the builder handle multi-level (model switch across bundle boundaries)?

**Findings against the code (jc/jce develop):**

1. **One model per session, not per resource.** `JsonBundle.open(mainFile, resolver, debug)` (jc `JsonBundle.java:193`) parses all registered resources — including the import-wired ones — with the *calling* definition (`JsonSystem.of(main.getExpectedBox(), main)`, `JsonBundle.java:737`; `WoodProviderBox` carries no own descriptor). There is no per-resource model adoption at parse level (`RootParser` does not read `_woodModel`).
2. **Edit layer actively adopts our model.** `EditBundle.open(mainFile, resolver)` (jce `EditBundle.java:78`) converts all registered resources; sub-resources *without* own `_woodModel` get the main's model via `adoptBundleModelFromMain` (`:130-136`). Only resources with their own description adopt their meta model (`adoptMetaDescriptorIfDescription`, `:128`).
3. **No transitive imports.** `BundleImportResolver` is "strict by decision": *no transitive resolution* (`BundleImportResolver.java:33`) — the imports of the imported bundle are not resolved/registered. The wiring closure (`enqueueWiredSynonyms`, `JsonBundle.java:792`) is only the transitive hull of already *wired* namespaces, no import-of-import.
4. **BuilderService is single-model.** Builders are resolved per type within exactly one `JsonModelDescriptor`; a model switch across bundle boundaries (external model for imported objects) is not provided in the convert layer.

**Consequence / risk (confirmed):** imported objects land in our LinkingSet with **our** model and are deserialized with **our** builders — even if the external bundle declares a different model. Same models (the normal case) are uncritical; different models are currently *not* detected and not treated with external builders — deserialization can fail or mis-type without a clear error.

**Options (for discussion, nothing implemented):**
- (a) Strict: allow an import only if the imported bundle carries no own `_woodModel` or it is identical (hash) to ours; otherwise warning/refuse. Cheap, clear.
- (b) Multi-level: load each imported resource's own model and switch per resource during convert (builder per namespace). Costly: LinkingSet IDs across models, builder switch in `BuilderService`, cycles across bundle boundaries.
- (c) Middle: convert imported resources with their own `_woodModel` individually (edit layer: `adoptMetaDescriptorIfDescription` already does that), but LinkingSet/link resolution stays on our model — links into foreign models type as our field type.

**Recommendation v1:** (a) — check model identity during wiring (descriptor hash), divergent imports as warning with guidance (consistent with unresolved-soft), (b) as outlook.

### TODO (§12, still open)

- [ ] During wiring, check model identity: compare the hash of the imported bundle's `_woodModel`/descriptor against ours; divergent → warning with guidance (unresolved-soft style), never silently mis-typed (option a).
- [ ] Document the decision whether resources with their own `_woodModel` are allowed in an import (option c) or refused entirely (a).
- [ ] Test: bundle imports a resource with a different model → expected warning, session still opens, links dangle soft.
- [ ] Outlook (b) multi-level (builder per namespace) to be elaborated as its own concept if needed.
