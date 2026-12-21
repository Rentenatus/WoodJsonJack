# Concept: Model View — third right-pane mode (model understanding)

**Status:** fully implemented and merged to `develop` (phase 1: mode triad + banner + model tree + selection left→right + shared cache; phase 2: inverse highlighting right→left via multi-selection + descriptor index maps typeName/fieldName; wjj suite 309/309).
**Scope:** WoodJsonJack (`src/de/jare/tree/ui`), right side of the dual-tree container
**Builds on:** `tree-diff-view.md` (DIFF mode of the right pane), `object-pane-wood-links.md` §11 (DEPENDENCIES mode)
**Decisions (fixed):**
1. The right model tree shows the **description file** (editable source, consistent with the editor approach) — loaded as its own `EditTree`.
2. Inverse highlighting (click right → all occurrences left) is **phase 2**.
3. **MODEL and DIFF are mutually exclusive** ("there can be only one"); you can always return to diffing (mode history / `rediff()`).

---

## 1. Starting point (current state on develop)

The right pane of `JackEditTreeContainer` (`ui/JackEditTreeContainer.java:23`) today has two modes, **per tab**:

| Mode | Switch | Controller | Content right |
|---|---|---|---|
| DEPENDENCIES (default) | link checkbox (`toggleLinkView`, line 441) | `DependenciesPaneController` + `DependenciesLinkOverlay` + status label | link target as tree; selection left → debounce (2 s) → `syncNow()` → `right.setModel(new JackTreeModel(result.tree()))` + `selectIn(right, target)` (`DependenciesPaneController.java:266-280`) |
| DIFF | diff checkbox (`onDiffToggle`) | `DiffViewController` + red banner (Report/Take all/Re-diff/Close) | `deepCopy` of the counterpart; selection coupler with `syncingSelection` guard (lines 397-404) |

Visibility logic today: `dependencies = paneVisible && !diffOpen` (line 221) — while a diff is open, DEPENDENCIES is paused.

**Existing building blocks the feature uses directly:**

- Load model tree: `JsonTreeConverter.fromJsonFile(File)` (jce `editor/core/JsonTreeConverter.java:59`) creates a standalone `EditTree`; `EditTree.getDescriptionFilePath()` (jce `editor/core/EditTree.java:1106`) returns the path; auto-load precedent in `JackMainActions.loadJsonFile` (`ui/JackMainActions.java:86-94`).
- Hang into JTree: `new JackTreeModel(editTree)` (`control/model/JackTreeModel.java:29`), selection via `findNodeById` (line 133) / `selectIn` (DependenciesPaneController).
- Read-only right tree: `rightTree.setReadonly(true)` is already set in the container constructor (line 75).
- Mapping instance → declaration exists in jce: `EditNodeObject.getJsonType(): JsonTypeDescriptor` (`EditNodeObject.java:336`), `EditNodeProperty.getJsonField(): JsonFieldDescriptor` (`EditNodeProperty.java:182`); names via `JsonTypeDescriptor.getTypeName()` / `JsonFieldDescriptor.getFieldName()`.
- Cross-tab/file navigation exists: `WoodWindow.openFileAndSelect` (line 420), `SearchResultPanel.selectNodeInTree` (line 497).

## 2. Core idea

Third mode **MODEL** in the right pane:

- **Left** the instance tree of the active tab (with loaded `JsonModelDescriptor`).
- **Right** the **description file as its own model** — own `EditTree`, read-only, in the right pane.
- **Click/selection left** on a node with a type or field → the declaration is **selected right** (plus scroll + short highlight).

This reads the document (left) and its model (right) side by side — "model understanding" without a tab switch.

## 3. Mode model

`enum PaneMode { DEPENDENCIES, DIFF, MODEL }` per `JackEditTreeContainer` (still per tab, never global).

Transitions:

```
DEPENDENCIES ──model on──▶ MODEL
MODEL ──model off / close──▶ DEPENDENCIES (or lastMode, see below)
DEPENDENCIES ──diff on──▶ DIFF          (as today)
DIFF ──diff off / close──▶ DEPENDENCIES (as today)
DIFF ──model on──▶ MODEL   (closes DIFF; diff context remains in DiffViewController → rediff()/diff checkbox brings it back)
MODEL ──diff on──▶ DIFF    (closes MODEL)
```

"Coming back to diffing": when MODEL is opened, an open DIFF is closed but **not destroyed** — `DiffViewController` keeps `oursTree/theirsRoot/kind` and `rediff()` (or re-checking the diff checkbox) restores the diff. Conversely, opening DIFF closes an active MODEL (back to DEPENDENCIES or lastMode). So only **one** overlay mode (DIFF or MODEL) is ever active; DEPENDENCIES is the default/fallback.

Visibility: today `dependencies = paneVisible && !diffOpen` → extend to `dependencies = paneVisible && !diffOpen && !modelOpen`; analogously `modelOpen` controls banner + right pane.

## 4. Model tree on the right (description file as source)

1. Path: `leftEditTree.getDescriptionFilePath()`; if `null` → first **bundle-model check** (`isBundleModelTree`): if the left tab itself is the bundle model (description opened as a sub-resource — meta descriptor adopted via `adoptMetaDescriptorIfDescription`, `getDescriptionFilePath()==null`, and the tree identifiable in the bundle synonyms via `findBySynonym`), the **file-less meta model** is shown: meta descriptor (`JsonModelDescriptorDefinition.getInstance().getModel().getOrCreateDescriptor()`) serialized in-memory via `JsonObjectWriter.writeToString(meta, def, def.getRootClass())` and loaded as EditTree on the right via `JsonTreeConverter.fromJsonString(json, "meta")` — entirely without a file. Otherwise **bundle fallback**: description of the bundle main tree (`EditBundle.getMainTree().getDescriptionFilePath()`, resolved against its origin file) — a sub-resource tab carries no own `_woodModel`. If there is still no descriptor afterwards → MODEL unavailable, banner "no description". Relative `_woodModel` paths resolve against the origin file (`WoodElementResolver.findDescriptionFile`), not against the CWD.
2. Load: `modelEditTree = JsonTreeConverter.fromJsonFile(descrFile)`; `right.setModel(new JackTreeModel(modelEditTree))`; `rightTree.setReadonly(true)` (existing).
3. **Cache:** `Map<String canonicalPath, EditTree>` (in `WoodWindow` or `BundleSessionController`), key = canonical path; on open check mtime and reload on change (invalidation when saving the description happens via `SaveFileActions` anyway). Same model on repeated open → only selection, no rebuild (analogous to `DependenciesPaneController.apply`: "swap only when the right pane does not already show the target's tree").
4. **Banner** (analogous to `diffBanner`, lines 88-119): badge "MODEL", label with the description file name, close button "x" → back to `lastMode` (default DEPENDENCIES). Divider narrow as in dependencies mode (`EXPANDED_DIVIDER_SIZE = 2`).
5. Editing the model: read-only on the right; open own tab for editing via `openFileAndSelect(descrFile, …)`.

## 5. Selection left → right (phase 1, core mechanics)

Selection listener on the leftTree (like `DependenciesPaneController.activate()`, same debounce `DEFAULT_SYNC_DELAY_MS = 2000`):

- `EditNodeObject` with `getJsonType() != null` → target in the model tree: node whose name == `jsonType.getTypeName()` (type declaration).
- `EditNodeProperty` with `getJsonField() != null` → target: node with name == `jsonField.getFieldName()`, preferably under the parent type node (`parentObject.getJsonType().getTypeName()`).
- Nodes without type/field (value node, object without resolved type) → no selection on the right, status label "no type/field on node".

Implementation: `selectInRight(declaration)` + `scrollPathToVisible`, **`syncingSelection` guard** against feedback loops (precedent `DiffViewController` lines 397-404). The **soft connection line on the glass pane** (`DependenciesLinkOverlay`, `layeredPane`) is reused: in MODEL mode it draws from the left instance to the right declaration (`ModelViewController.modelLineEndpoints`, `currentLeft`/`currentDecl`; `JackEditTreeContainer.updateDependenciesMode` activates the overlay for `dependencies || modelOpen`).

Name matching is v1; during implementation, check whether the model tree itself carries a descriptor (`modelTree.getJsonModelDescriptor()`) and make the mapping more robust through it (instead of pure name matching).

**Implemented refinement (descriptor-level indexing):** `indexModelNode` builds the indexes from the model tree's descriptor CONTENT (`typeName`/`fieldName` child values, array-style `fields`/`constructorParams` entries), not from display node names; `declarationOf` resolves `"typeName#fieldName"` keys with a field-name-only fallback. Type-descriptor detection checks the child `fields` OR `constructorParams` (the meta-model field is `constructorParams`, `JsonModelDescriptorDefinition.java:118` — an earlier `constructParams` spelling was a typo and never matched). All descriptor keys are referenced via `JsonTerms.TERM_*` constants (jc), so such a typo is now a compile-time error (wood-structure.md "Model descriptor (meta-model) keys").

**Object pane hook — implemented:** a row selection in the bottom Object pane (`JsonJackObjectPane` fields table) reports the row's `EditNodeProperty` through `setModelSyncHook(...)`; `WoodWindow` wires it to the active container's `ModelViewController.syncFromObjectPane(property)`, which runs the same debounced left→right sync as a tree click (so clicking e.g. `repoName` in the Object pane selects the `constructorParams` entry in the right model pane). Header/synthetic rows pass `null` and are ignored, as is any call while the mode is inactive. Tests: `ModelViewControllerNGTest.objectPaneSyncSelectsFieldDeclarationInRightPane`, `JsonJackObjectPaneSyncHookNGTest` (hook firing + silent header row + no-hook safety).

## 6. UI

- Third checkbox **"Model"** in the tree header next to link/diff (`JackEditTree.java:82-105`), coupled to both trees via the existing `syncingToggles` mechanism.
- Banner as in §4. Reuse the status label (`dependenciesStatusLabel` pattern) for "no description" / "no type/field".
- Mode display in the right pane header analogous to the `TreeDiffSides` badge.

## 7. Phase 2: inverse highlighting — **implemented** (incl. overlay **line bundle**: every instance left → declaration right)

Selection **right** on a type/field node in the model tree → all instances **left** with this type/field are selected (multi-selection, `DISCONTIGUOUS_TREE_SELECTION`) and the first hit is scrolled into the viewport. Implementation: `ModelViewController.instancesOf(declName)` traverses the left `EditTree` and collects objects with `getJsonType().getTypeName() == name` as well as properties with `getJsonField().getFieldName() == name`; `syncRightNow()` sets the selection under the `syncingSelection` guard (no feedback loop into the left→right sync). No hit → the left selection stays. **Line bundle:** all hits land in `currentLefts`, `modelLinePairs(host)` returns one rectangle pair per instance (measured label boxes via `labelBoundsOf`, cap 100); the overlay draws one line per pair via `drawLink` in MODEL mode — right selection = a bundle from the declaration to all instances, left selection = single line (`currentLefts` = singleton).

## 8. Implementation steps (proposal, branch `feature/modelview`)

1. ~~`PaneMode` enum + mode logic~~ **done** (`PaneMode`, `modelOpen`/`showModelPane()`/`closeModelView(lastMode)`, Model checkbox in `JackEditTree`).
2. ~~New class `ui/ModelViewController.java`~~ **done** (`activate()/deactivate()/flush()/syncNow()`, debounce, cache via `setModelCache`, banner label).
3. ~~Model tree load + cache~~ **done** (`openModel(File)` with mtime/size cache; shared cache: `WoodWindow.modelCache`, wired in `BundleSessionController.wireDependenciesController`; read-only rightTree; banner + close → `lastMode`; DIFF↔MODEL mutual exclusion).
4. ~~Mapping selection left → right~~ **done** (`declarationOf(node)`: type via `getJsonType().getTypeName()`, field via `getJsonField().getFieldName()` preferably under the parent type; `selectInRight` + scroll; `syncingSelection` guard).
5. ~~Tests + docs~~ **done** (`ModelViewModeNGTest` 3/3, `ModelViewControllerNGTest` 5/5, in `wjj_testng.xml`).

## 9. Tests

`ModelViewControllerNGTest` (analogous to `DependenciesPaneControllerNGTest`, 5/5, registered in `test_assets/wjj_testng.xml`):

1. Object click (with `jsonType`) selects the type declaration on the right (name match), incl. scroll.
2. Property click (with `jsonField`) selects the field declaration under the parent type on the right.
3. Node without type/field → status label, right selection unchanged.
4. No descriptor loaded → MODEL unavailable / status "no description".
5. Mode switches DEPENDENCIES ↔ MODEL ↔ DIFF: only one overlay active; after MODEL close → lastMode; diff context survives MODEL (rediff after returning from MODEL).

Plus cache test: open the same description twice → no rebuild; mtime change → reload.

## 10. Open points

- Name match vs. descriptor match in the model tree (v1: name; later possibly via `modelTree.getJsonModelDescriptor()`).
- MODEL without descriptor on the left tree (e.g. bundle-wide description) — v1: only when `getJsonModelDescriptor() != null`.
- Should MODEL in a bundle context use the description of the active bundle resource (provider synonym)? — to be clarified during implementation.

## References (research, 2025–2026) — projectional editing & bidirectional transformations

- Berger, "Efficiency of Projectional Editing: A Controlled Experiment" (FSE 2016): https://www.cse.chalmers.se/~bergert/paper/2016-fse-projectional.pdf
- "Bidirectionalization for the Common People" (2025, BX lenses): https://arxiv.org/abs/2502.18954
- "Projectional vs Textual Editors: Closing the Gap for DSLs" (Tomasetti): https://tomassetti.me/textual-and-projectional-editors-a-gap/
- JetBrains MPS projectional workbench: https://gsd.uwaterloo.ca/projectional-workbenches.html
