# WoodJsonJack
Wood Json Jack is a developer‑friendly JSON editor designed for everyone who has ever gotten lost in a forest of nested objects.

## Ecosystem layering
WoodJsonJack is the top layer of a small ecosystem:
`jsonCasted` (base library) → `jsonCasted_edit` (editor framework) → **WoodHarness** (agent harness, own project `jsonCasted_harnes`, artifact `jsoncasted-harnes`, package `de.jare.harness`) → **WoodJsonJack** (this Swing editor, `src/`).
WoodHarness is host-agnostic: it depends only on jsonCasted/jsonpost and talks to its host (WJJ today, a TUI later) exclusively through the SPI `de.jare.harness.spi.HarnessHost` / `HarnessView`. See `docs/concepts/harness.md` in the jsonCasted_harnes repo.

**Note:** WoodHarness is still **experimental and under active development.** The architecture and SPI separation described above are in place and the harness runs against local Ollama models (the AI assistant pane shows live loop actions and the final answer), but it is not yet a stable product — expect breaking changes in `assets/harness/harness-model.json` and the `de.jare.harness` API of the jsonCasted_harnes project.

---

## Two Edit Modes: Soft and Hard

Most model-driven editors — Eclipse EMF, for example — know only one mode: every change is
validated against the model immediately, and an invalid state is rejected before it exists.
Safe, but narrow: you can never sketch a structure first and bind it to the model later.

Wood Json Jack offers both worlds on the same tree:

- **Soft mode** — the free sketch. Edit names and values as you like; the background parser
  follows asynchronously and marks what does not fit the model (red node labels, parse
  problems in the fast log). The change stays, you keep working.
- **Hard mode** — the strict counterpart, validated in real time rather than later: every
  change is parsed synchronously with the command. Names edit through comboboxes of the
  permissible fields of the owning type, so the model guides the edit instead of judging
  afterwards. A rename the parser refuses is rolled back — never silently, but with an
  entry in the fast log and the fast log message window. Duplicate field names in the
  parent object are checked and rolled back alike.

Switch between the modes at any time; the hard mode accepts only a fully verified tree.

---

## View Modes: Dependencies, Diff, Model

Next to the soft/hard *edit* modes, the main pane's right side has three *view* modes (exactly one active at a time — Diff and Model replace the Dependencies view and can be switched back at any time):

- **Dependencies** — the default view of the right pane: clicking a link reference stub in the left tree selects its target in the right pane; a link into another file switches the right tree to that file (with a back stack). Stub and target are connected by a soft link line on the glass-pane overlay above the split pane.
- **Diff** — two trees side by side (left/right) with a unified diff of the two documents; changed regions are highlighted. When the trees are shifted (inserts/deletes between the selected node and its counterpart), the overlay draws a counterpart line from the selected left node to its right counterpart — in parallel trees no line is drawn, the selection alone says it.
- **Model** — the left tree stays, and the right pane shows the file's model description (the `_woodModel` description as its own editable tree). Selecting a type or field on the left selects its declaration on the right, and vice versa; matching declarations are connected by link lines drawn on an overlay above the split pane (lines are clamped to the visible tree area and to the right pane's start, so long labels never get overdrawn). Bundle models (a model opened from a description file) get an in-memory meta-model, so the right pane works without a separate file.

The mode toggles (Deps / Diff / Model) live once in the header row of the pane, next to the close button. The overlay repaint is debounced (400 ms) and only runs while the tab is actually shown.

---

## Projects and Bundles

A project (`.wood/project.json`) groups JSON files into **bundles** (a folder with a `.woodbundle.json` descriptor: `name`, `main`, `files`, `imports`). The project sidebar (left of the tabs) lists bundles and their files; double-clicking an entry selects the already-open tab instead of parsing a second copy, and an explicit re-open warns and opens an **ISOLATED** read-only copy that does not participate in import wiring.

- **Cross-bundle links by name, not by path:** a bundle declares `imports` in its descriptor (`{ "bundle": "base", "item": "x.json"? }`). On open inside a project, the `BundleResolver` resolves them by bundle name, wires the imported namespaces, and `syn::id` links resolve across bundle boundaries (`bundleName::id`, item base name for non-main files). Unresolved imports stay soft: warning + guidance in the imports dialog, never data loss.
- **Clone / Duplicate dialog:** a bundle (open or closed) can be duplicated deep, shallow, or mixed (per-item choice in a table; the main file is always deep-copied with an editable target name). Shallow copies convert bundle-owned external references into `imports` instead of `../` paths; loose external files stay file-relative. Ambiguous wiring is refused with rollback.
- **Rename** of a bundle or a single bundle item rewrites all references on disk (session-delegated when the bundle is the active open session).
- **BAK snapshots:** "Snapshot (BAK) now" freezes a self-contained copy of the whole bundle below `.wood/bak/<bundle>/<contentHash>/` (dedupe by hash, prune to newest 20); "BAK stands..." lists them and opens one as ISOLATED for diffing against the working tree.
- Helpers in the bundle/item menus: **Copy as Path**, **Show in Explorer**.

See `docs/concepts/project-imports.md` and `docs/concepts/project-view.md` for the concepts.

---

## Wood Json Jack vs. the Eclipse EMF Editor

The generic Eclipse EMF tree editor is the classic reference point for model-driven editing:
a generated editor per metamodel, strictly model-driven, every step dictated by Ecore.
Wood Json Jack takes the opposite route for JSON — one generic editor, fed by
self-describing model descriptions, with both edit modes on the same tree.

| Aspect | Eclipse EMF editor | Wood Json Jack |
|---|---|---|
| Metamodel | Ecore metamodel; an editor is generated per model | Self-describing JSON description files; one generic editor for every model |
| Edit principle | One mode only: the model dictates every step, an invalid state is rejected before it exists | Two modes on the same tree: the free soft sketch and the strictly validated hard mode |
| Sketching | Not possible — the metamodel must exist first and in full | Soft mode: edit names, values and structure freely; the background parser follows asynchronously and marks what does not fit |
| Hard validation | Largely by construction (features and child types are filtered), the rest via live diagnostics | Synchronous parse with every command; a refused rename rolls back transactionally |
| Renaming | Feature names are part of the metamodel, not of the instance — no rename in the tree | Renames re-bind the instance to another declared field; in hard mode a combobox offers only the permissible names, free text in soft mode |
| Adding elements | Filtered child menu, only permissible containment types | Same source of truth in hard mode (`HardEditAdvisor`), free in soft mode; the Object pane shows missing declared fields as empty rows — an edit creates the child |
| Duplicate fields | Impossible by construction | Allowed transiently in soft mode; in hard mode the rename guard checks the cardinality of the parent and rolls a duplicate back |
| Error feedback | Problems view and validation decorators on the nodes | Red node labels, parse problems in the fast log, and the fast log message window opens on every refused hard change — a refusal is never silent |
| Undo / Redo | Command stack of the editing domain | Undoable commands as well — including the rollback of refused hard renames and re-binding primitive value edits in both modes |
| References | EReferences with cross-document proxies resolved by the resource set | Wood links (`_woodLink`): loss-free import and export, reference stubs, deleted but referenced objects stay selectable in the linking set |
| Display labels | Generated item providers / label features per type | `@editString` annotation per type (annotation concept): the declaration value is the default template — the description model itself renders `describedTypes` entries as `Type ${typeName}:${nodeType}` and the maps as `map[${size}]`. Placeholders `${field}`, `${key}` (member/map key), `${woodId}`, `${jsonType}`, meta `${size}`/`${length}`/`${type}` with a filter chain (`|upper`, `|substr:a:b`, `|default:'…'`), evaluated by `EditStringEvaluator` in tree and panes |
| Element type restriction of collections | EReference/containment type bounds in Ecore | `@allowedTypeKeys:<field>` field-level annotation: a whitelist of concrete type keys per collection field; hard mode validates it (`model.allowedTypeKeys`) and the add menu offers only the allowed types |
| Sorting array entries | None — list order is manual | `@sortableList:<field>` whitelist plus named comparator declarations on the field (`DslComparatorDef`: name + DSL spec like `"age, -lower(name)"`, pure data, no class loading); the popup's Sort submenu runs one undoable `SortNodesCommand`, only model-resolved rows take part |
| UI toolkit | SWT/JFace: tree plus property sheet | Swing: tree plus the Attributes and Object panes — sandbox views that show model side and instance side of the same node, with comboboxes and detail dialogs |
| Serialization | XMI (or a generated JSON format) | JSON, loss-free round trip including links and annotations |
| Code generation | `.genmodel` (XMI decorator model) decides per class which artifacts are generated (interface/impl/…); JET/Acceleo templates are XML/Ecore models; merge-safe regeneration with protected user-code regions | Concept stage. The key difference: in EMF, the *how* (JET XML template) and the *what* (genmodel XMI) are separate, binary artifacts — with us both live in the same typed JSON world: the generator tree is edited by the same wjj editor as the instances, with validation, undo, diff and `_woodLink`s (Acceleo MTL, `.mtl` with `[template]`/`[file]`/`[for]`, is the textual variant — our tree is the structured equivalent, no text parser). Construct: GeneratorSet → rule(scope over types, artifact kind) → ordered generator list → Emit/ForEach/If/Ref tree; fragments linked via `_woodLink`, project overrides bundle; wholesale regeneration into the readonly `gen` partition — `docs/concepts/generator-as-model.md`, `docs/concepts/artifact-generation.md` |

Both worlds share the same goal — an instance that provably fits its model. The difference
is the road: EMF insists on it from the first click, Wood Json Jack lets you sketch first
and verifies on demand — and is just as strict once you switch to hard mode.

---

## Support 🐾
If you like my projects, consider [supporting my work](https://github.com/sponsors/Rentenatus) (and feeding Mistral 🐱)! 

---
