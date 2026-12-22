# Model Editor Concept (WoodJsonJack) — the JSON-native modeling editor as an EMF alternative

## Purpose and scope

This concept defines what the Wood editor (WoodJsonJack + jsonCasted + jsonCasted_edit) must
become so that **core/kernel developers** (Rechenkern-Entwickler) accept it as a *better*
alternative to the Eclipse Modeling Framework (EMF) for **JSON files with model context** —
i.e. for editing instances of metamodels that are themselves JSON documents.

Scope: the modeling editor stack (parse, tree, diff/merge, validation, project/bundle layer,
persistence, scale). Out of scope: the AI harness (covered by `docs/concepts/harness.md` in the
jsonCasted_harnes repo), theming, settings.

**Parse modes (terminology, `ParseMode` in jce):** there are exactly three —
`WITHOUT_SEMANTICS` ("ohne parsen", no type parsing at all, like a tree without a model),
`SOFT_PARSE` (background parser re-parses edited nodes on the fly) and `HARD_PARSE`
(synchronous parse after every change, rejected while any node is not OKAY). Soft and hard
both require a loaded model descriptor: without a valid model the parser sleeps exactly like in
WITHOUT_SEMANTICS (`EditTree.java:1719`) — so a tree without model or with a model error
(`modelError`, see jc `validation.md` §8) can only be edited in the without-parse mode; soft and
hard parse are both unavailable there.

Reference point: EMF/Eclipse Modeling and its ecosystem (Ecore, EMF.Edit, EMF Validation/OCL,
EMF Compare/DiffMerge, EMF Transaction, CDO, Xtext, Sirius/GMF/Graphiti, Acceleo/JET,
ATL/QVTo/Henshin, EMF-IncQuery/VIATRA, NeoEMF/Teneo, Edapt, EMF Forms, EMF Cloud/emfjson/GLSP).
Sources in §7.

---

## 1. Why scalability is a problem *today* (root-cause analysis)

Evidence gathered by source analysis (rewisp) of the three repos; every claim points at code.

### 1.1 The whole file becomes a DOM in heap — twice (base-DOM half FIXED for plain imports: sidecar base, see §5 P0 row 3; bundle branch still open — agreed concept in the §5 note below)

- `JsonParserService.parse(File)` → `RootParser.parse(ParseStreamReader, …)` builds a complete
  `JsonNode` tree (`JsonResource`) in memory. The reader streams chars, but the tree is fully
  materialized. There is no streaming/lazy DOM.
- `JsonTreeConverter.fromJsonFile` then converts that DOM into an `EditNode` tree (`EditTree`).
  After conversion **both** live side by side: `EditTree` keeps `baseSnapshot` (a `JsonResource`
  DOM copy, `EditTree.java` field `baseSnapshot`, set by `adoptSavedBase` after every save) plus
  the `EditNode` tree, `EditLinkingSet`, `parseQueue`, `pendingNodes`. → **~2× model size** in heap
  per open tree.
- `JackMainActions.diskDiff` additionally loads the disk copy (`JsonTreeConverter.fromJsonFile`)
  while `ours` + `baseSnapshot` are alive → **~3× model size** during every disk diff / W3 view
  (`DiffViewController` holds ours, theirs, base).

### 1.2 The writer builds the whole output as one heap string

- `EditTreeWriter.toJsonString(EditTree)` appends into a single `StringBuilder`;
  `toJsonFile` then does `Files.write(target, toJsonString(tree).getBytes(UTF_8))` → the file
  exists as String **and** byte[] at once. `JsonObjectWriter.writeToString` has the same shape.
- The observed OOM (`OutOfMemoryError` at `ArrayList.grow` ← `NodeWriteWalker.writeNodeArrayItems`)
  came from the buffered writer path on a harness save whose payload had grown huge. The
  streaming direction already exists — `PrintStrategy` writes to a `PrintWriter`, and the harness
  uses `AtomicFileWrite.writeNode` (streaming + write-temp-rename) for lineage — but
  `EditTreeWriter` bypasses it with the StringBuilder. There is **no output cap**
  (`MAX_OUTPUT_BYTES` does not exist anywhere) and no pruning of the in-memory structure before
  write.

### 1.3 Unbounded growth structures (the harness log is the canary)

- `TaskData` carries `List<CalcCall> calls` and `List<CallLogEntry> calculatorLog`, appended on
  every loop iteration (`appendCalcCall`, `logCall`) with **no cap** — the live run showed
  `seq=581+` command entries for one tiny prompt. `CallLogEntry.toJson` already truncates payload
  values at 500 chars with the comment "rawAnswer can be long and would blow up the saved log
  on long runs (OOM in the JSON writer)" — i.e. the writer OOM was already hit and patched at the
  payload level, not at the structure level.
- `HarnessLineage` caps persisted versions at `MAX_VERSIONS = 20`, each a **full model snapshot**,
  and writes via `AtomicFileWrite` — correct pattern, but only applied there.
- `FastLog` has `MAX_FAST_LOG_ENTRIES`; the command/call log has none. The UI-side symptom was the
  `ConcurrentModificationException` in `HarnessViewPanel.buildNode` while the model mutated under
  the EDT.

### 1.4 No indexes: id lookup is a full tree walk (index idea parked as UNDECIDED — see the note in §5)

- `EditTree.findNodeById(long)` / `findNodeByIdAndRange(...)` recurse the whole tree. There is no
  `Map<Long, EditNode>` index. Every link resolution (`EditBundle.resolveLink`,
  `EditLinkingSet`) therefore costs O(n) on large models → O(n²) for link-heavy models.

### 1.5 Diff/merge materializes everything at once

- `TreeDiffer` builds the full `DiffReport` (all `DeltaOp`s) plus hash maps
  (`addsByHash`, `removesByHash`, `pendingMoves`, `newOrder`). `MerkleHasher.nodeHash` is O(subtree)
  per node with cached child hashes (O(n) total, fine), but the report itself is O(differences) in
  heap, and the diff view holds 2–3 full trees (see 1.1). No streaming diff, no pagination.

### 1.6 Eager bundle loading (lazy variant PARKED — see note in §5; editor reads whole resources anyway)

- `JsonBundle.open` → `loadProviderGraph` loads and registers **every** referenced file
  eagerly; `EditBundle` converts each into its own `EditTree` (each with its own `baseSnapshot`).
  A large bundle = the whole graph in heap, no proxy/lazy loading at the editor level.

### 1.7 Swing without virtualization

- `JackTreeModel` wraps the full `EditNode` tree; JTree renders visible rows only, but structural
  events, search (`SearchResultPanel` holds all results), and the attribute/object table models
  all assume the full model is cheap to walk. No paging, no virtual table.

### 1.8 Summary table

| # | Root cause | Evidence | Heap effect |
|---|-----------|----------|-------------|
| 1 | DOM parse + parallel EditTree + baseSnapshot | `RootParser.parse`, `EditTree.baseSnapshot`, `JsonTreeConverter` | ~2–3× model |
| 2 | Whole-file String/byte[] writer, no cap | `EditTreeWriter.toJsonString/toJsonFile`, `JsonObjectWriter.writeToString` | ~2× file size at save; OOM observed |
| 3 | Unbounded call/command logs | `TaskData.calls/calculatorLog`, `CallLogEntry` 500-char patch comment, `HarnessLineage.MAX_VERSIONS` | grows per run |
| 4 | No id index, recursive lookup | `EditTree.findNodeById*` | O(n) per link resolution |
| 5 | Full diff report + 3 trees in view | `TreeDiffer`, `DiffReport`, `diskDiff` | O(diff) + 3× model |
| 6 | Eager bundle graph | `JsonBundle.loadProviderGraph`, `EditBundle` | whole graph in heap |
| 7 | No UI virtualization | `JackTreeModel`, `SearchResultPanel` | EDT + memory pressure |

---

## 2. What EMF/Eclipse Modeling offers (the reference bar)

Grouped by visibility, from the ecosystem research (§7).

### 2.1 Markante features (what a modeler expects immediately)

1. **Self-describing metamodel** — Ecore (EMOF/MOF 2.4), editable in its own editor; metamodel
   and instances in one framework.
2. **Generic typed tree editor with commands + undo/redo** — EMF.Edit generated editor
   (ItemProvider, `AdapterFactoryEditingDomain`, command stack).
3. **Typed child proposals** from the metamodel (child descriptors).
4. **Validation with problem markers** — EMF Validation + OCL, live and batch, Problems view.
5. **3-way diff/merge** — EMF Compare (scopes, filters, git integration), EMF DiffMerge
   (change model, policies, undoable merges).
6. **Search / find-references / rename refactoring** with link updates.
7. **Workspace/project layer** with natures, linked/external resources, incremental builders
   that feed markers.
8. **Cross-resource references with proxies** — `EReference`/`eOpposite`, `EcoreUtil.resolve`,
   pluggable `URIConverter`/`URIHandler` (archive/http), save/load options.

### 2.2 Beliebte features (daily work)

Properties view, outline, multi-page editors, split editors, clipboard, themes/dark mode,
local history, recent files, code templates + save participants, error log, compare editor,
content assist/quick fixes, working sets, perspectives, Mylyn task context.

### 2.3 Seltene, but decisive for kernel developers

- **Scale**: NeoEMF (Blueprints/MapDB, billions of objects), EMF Index/Query2, lazy loading,
  model fragmentation.
- **Incremental queries / live validation**: EMF-IncQuery/VIATRA graph patterns, incremental
  match sets, backwards navigation without `eOpposite`, derived features via queries.
- **Transactions**: EMF Transaction (read/write transactions, locks, pre-commit rollback,
  validation inside transactions).
- **Change recording / change model**: `ChangeRecorder` → change metamodel (basis of DiffMerge
  and CDO).
- **Collaboration / model server**: CDO (offline clients, branches, audits/time machine, access
  control), EMFStore.
- **Migration**: Edapt records metamodel changes and migrates instances.
- **Code generation**: Acceleo (MTL), JET/Xpand; genmodel merge-safe regeneration. (We replace
  this with reflection/dynamic models — no codegen needed for editing, but kernel devs still
  need *artifact* generation — as an optional model-first pre-layer, see
  `artifact-generation.md`.)
- **Textual DSLs**: Xtext (grammar → Ecore, scoping, linking, quick fixes, formatter, serializer).
- **Diagrams**: Sirius (viewpoints per ISO 42010, interpreted without codegen, synchronized
  diagram/table/tree editors, validation in diagrams), GMF (notation decoupled from semantics),
  Graphiti (fast POJO diagrams), Papyrus (UML/SysML).
- **M2M transformations**: ATL, QVT-O/R, Henshin (graph transformation + state-space exploration),
  Epsilon.
- **Web/cloud**: EMF Cloud — emfjson-jackson (JSON binding via Jackson), GLSP (diagrams in the
  browser), REST model servers.
- **Persistence backends**: pluggable `EStore`, Teneo/Hibernate (RDBMS), CDO, NeoEMF.
- **Declarative UI**: EMF Forms/ECP — the view model is itself an EMF model with renderer
  services and databinding.
- **Headless/API-first**: EMF core is a plain library; the IDE is an add-on.

### 2.4 Documented weaknesses of EMF (our opening)

Steep learning curve; XMI verbosity and poor git-friendliness; "lacking features … in scalable
cloud scenarios" for models@run-time (EMF+CDO study); forum analysis "The Problems with Eclipse
Modeling Tools" (Queen's Univ., MODELS'16). See §7.

---

## 3. Where WoodJsonJack stands today (from source analysis)

| Capability | State | Where |
|---|---|---|
| Metamodel as first-class JSON (reflection-based, no codegen) | ✅ | `JsonModel`/`JsonClass`/`JsonModelDescriptor`, definitions like `JsonWoodSettingsDefinition`, `WoodProjectDefinition` |
| Generic typed tree editor, commands, undo/redo, stash/clipboard | ✅ | `JackEditTree`/`JackTreeModel`, `de.jare.jsoncasted.editor.command.*`, `JackUndoManager`, `ClipboardManager` |
| Typed add proposals (hard parse mode) | ✅ | `HardEditMenuBuilder`/`HardEditAdvisor` |
| Validation framework | ◐ | `editor.core.validation.*` (validators, runner, diagnostics) + parse problems listener; no central Problems view with jump markers |
| 3-way diff/merge, Merkle hashes, cherry picks, save guard | ✅ (stronger than EMF for JSON: native git-diffable) | `jsoncasted.diff.*`, `DiffViewController`, `SaveGuard`, `JackMainActions.diskDiff/conflictDecision` |
| Cross-resource links, bundle graph, provider namespaces | ✅ | `JsonBundle`, `EditBundle`, `EditLinkingSet`, `_woodProviders`/`_woodLink`, `WoodProxyResolver` |
| Project layer with partition roles, external/readonly mounts | ✅ | `de.jare.jsoncasted.project.*`, `ProjectSidebar` |
| Annotations as in-model metadata | ✅ | `EditNodeAnnotation` |
| Rename with link awareness, search panel | ◐ | `RenameNodeCommand`, `SearchResultPanel`; no find-references index |
| Streaming/atomic persistence (harness lineage) | ◐ | `AtomicFileWrite.writeNode`, `HarnessLineage` — but not for trees/settings |
| Scale (indexes, lazy, streaming DOM, caps) | ❌ | §1 above |
| Incremental deterministic queries (IncQuery-like) | ❌ | only AI-based evaluate in the harness |
| Transactions | ❌ | — |
| Change model as API | ❌ | diff exists, no reusable change recording |
| Metamodel migration (Edapt-like) | ❌ | — |
| Artifact codegen (Acceleo-like) | ❌ | not needed for editing (reflection stays); optional model-first artifact codegen planned — see `artifact-generation.md` §4 |
| Textual DSL (Xtext-like) | ❌ | soft parse mode is adjacent |
| Diagrams (Sirius-like) | ❌ | — |
| Web/REST/JSON model server (EMF Cloud-like) | ❌ | but JSON-native = structural advantage |
| DB persistence backends | ❌ | files only |
| Collaboration server (CDO-like) | ❌ | git over files only |

### 3.1 What we deliberately do **better** than EMF

1. **JSON-native**: git diff/merge/review works out of the box; no XMI; no emfjson bridge needed
   for the web (EMF needs emfjson-jackson for exactly this).
2. **No codegen for editing**: metamodels via Java reflection (dynamic-EMF equivalent) — model
   changes need no regenerate/recompile cycle. (Optional artifact generation model.json → POJOs
   for kernel devs is a separate pre-layer, not needed for editing — see `artifact-generation.md`.)
3. **Modular models built in**: bundles + imports (path/version channels, resolver cache) +
   shared `EditTree`s per resource — EMF's ResourceSet+proxies as a projected filesystem.
4. **W3 merge + Merkle + cherry picks in the editor core**, plus a save-conflict quadrant
   (EDITED×OUTDATED) — EMF Compare is an add-on project.
5. **Project layer with roles and mounts** as JSON documents edited in the same editor.
6. **AI harness on top** (configurable loops/calculators in JSON) — nothing comparable in EMF.

---

## 4. Target architecture (layers)

```
┌──────────────────────── WoodJsonJack (Swing UI) ────────────────────────┐
│ tabs/popups/sidebar/search/problems-view/panes        ← virtualized views │
├──────────────────────── Editor layer (jsonCasted_edit) ──────────────────┤
│ EditTree + id-index + change recorder + transactions + validation runner │
│ lazy bundle resources (proxies), incremental reparse (exists), diff view  │
├──────────────────────── Core library (jsonCasted, headless) ─────────────┤
│ streaming parser (SAX-like events → DOM or direct EditTree)              │
│ streaming writer (PrintStrategy/AtomicFileWrite everywhere) + MAX_OUTPUT │
│ model index (id, path, type), incremental query engine (pattern DSL)     │
│ bundle graph lazy loading, project layer, Merkle diff engine             │
├──────────────────────── Optional servers ────────────────────────────────┤
│ REST/JSON model server, collaboration (CDO-like), DB persistence (EStore) │
└──────────────────────────────────────────────────────────────────────────┘
```

Binding rules:

1. **Headless first**: every editor feature is an API in jsonCasted/jsonCasted_edit; the Swing UI
   is a client. (EMF's own strength — keep it.)
2. **Never hold the model twice**: parse streams into one representation; `baseSnapshot` is
   stored as fingerprint + re-parseable reference, not a second DOM, or diffs run streaming.
3. **Every long-lived list has a cap** (config in the model/settings, like `MAX_VERSIONS`,
   `MAX_FAST_LOG_ENTRIES`): call logs, command history, search results, diff op lists (paged).
4. **Every writer streams** (`PrintStrategy`/`AtomicFileWrite`) with a configurable
   `MAX_OUTPUT_BYTES` guard and temp-rename atomicity; no whole-file String.
5. **Every lookup is indexed**: `Map<Long, EditNode>` maintained by the tree, path index,
   type index — no recursive walks in hot paths.
6. **Lazy by default**: bundle resources load on first touch (proxy), tree nodes render
   virtualized, diffs stream.

---

## 5. Roadmap (priorities for "better than EMF" acceptance by kernel devs)

| Prio | Item | EMF counterpart | Kills root cause |
|---|---|---|---|
| P0 | Streaming writer for trees + `MAX_OUTPUT_BYTES` + atomic temp-rename everywhere; cap `TaskData.calls`/`calculatorLog` | — (our OOM) | 1.2, 1.3 |
| P0 | Id/path/type index in `EditTree` (replace recursive `findNodeById`) — **status: UNDECIDED / parked, see note below** | EMF Index | 1.4 |
| P0 | Drop the second DOM: **done (plain imports AND bundle sessions)** — sidecar base copy (`BaseSnapshotFiles`, `.wood/tmp/base` or system tmp), lazy re-parse only on real W3/conflict, no re-parse after save, refcounted release on close. Bundle sessions rescue the layer-1 facts at open (sorted synonyms, dependents graph, origin paths, parse `LinkingSet` translated entry-wise into the `EditLinkingSet` via a transient `IdentityHashMap<JsonNode,EditNode>`) and then close the `JsonBundle` — see the note below | NeoEMF lazy loading | 1.1 |
| P1 | Lazy bundle resources (proxy load on resolve) — **status: PARKED, see note below** | EMF proxies | 1.6 |
| P1 | Validation markers: **v1 done** — `EditValidationRunner` tree validators also without descriptor; `ValidationMarkerBridge` in wjj feeds diagnostics into the search result view (new Message column, click→navigate incl. bundle tabs, bundle-resolvable dangling filtered); see validation-markers.md. Open: pattern DSL/IncQuery-style queries, tree decoration by severity | IncQuery/VIATRA, EMF Validation | — (AI harness is not a substitute) |
| P1 | Change recorder / change model API on top of the diff engine — **done (v1)**: `ChangeRecorder` (jc_edit `events`) listens on `HistoryManager`, ring buffer (cap 1000) of JSON-serializable records (timestamp, changeType CMD_EXECUTED/UNDONE/REDONE, commandType, description, action, affected edit-ids, transient command ref); journal persisted atomically via `BaseSnapshotFiles.journalFor` (`.wood/tmp/changes/<sha256>.json`) on every save (`WoodWindow.persistChangeJournal` from `JackMainActions.writeTree`), attached per tab in `addEditorTab`, detached in `closeEditorTab`; `load()` reads metadata, `replayOn(tree)` re-executes recorded commands best-effort (same-tree replay exact, cross-import best-effort because edit ids come from a global counter). Tests: `ChangeRecorderNGTest` 4/4 | ChangeRecorder/DiffMerge | 1.5 |
| P1 | Virtualized tree/table/search views (paging) | Eclipse views | 1.7 |
| P2 | Transaction layer (read/write, pre-commit validation) | EMF Transaction | — |
| P2 | Metamodel migration (Edapt-like) for JSON metamodels | Edapt | — |
| P2 | Artifact codegen engine (templates → any target language) | Acceleo/JET | — |
| P2 | REST/JSON model server (headless core serves models) | EMF Cloud/emfjson | — (our JSON advantage) |
| P3 | Textual DSL front-end (Xtext-like) for selected models | Xtext | — |
| P3 | Diagram editor (Sirius-like viewpoints) | Sirius/GMF/Graphiti/Papyrus | — |
| P3 | DB persistence backend + collaboration server | Teneo/EStore, CDO | — |

P0 = "does not crash / does not crawl on real models"; P1 = "kernel devs nod"; P2 = "team/production
ready"; P3 = "ecosystem parity".

> **Parked decision: lazy bundle loading (PARKED — low editor payoff).** EMF-style unresolved
> proxies were deliberately NOT adopted. Rationale: in the editor the resource is the unit of
> editing — modelling a compute kernel means reading the whole resource at edit time anyway, not
> just the already-linked woodIds, so lazy per-file loading only helps "open bundle, edit main
> only" sessions (heap at session open) and later the headless/REST server (P2). The real scale
> levers for one big resource are elsewhere: streaming writer (done), sidecar base (done),
> virtualized views (P1), the parked id index, and optional DOM-free direct parse into EditNode.
>
> **Parked decision: the id index in `EditTree` (UNDECIDED — do not implement yet).**
> Discussion outcome: a `Map<Long, EditNodeAbstract>` would make the id hop O(1) expected (bucket
> chain length is load-factor-bounded, ~1–2) instead of the current walk, whose per-level cost is
> an O(children) id scan plus a `timesRange > times` branch that degrades to a *full subtree scan*
> (`EditTree.findNodeByIdAndRange`, lines ~256–282), so the walk is O(depth × k) with k not
> reliably pruned and a natural O(n) worst case — while the map's worst case needs adversarial
> hash collisions. The interval (`left/times`) check itself must stay as an O(1) verification on
> the map candidate, because it carries the edit-history disambiguation semantics.
> **Open cost that parked it**: every reroll (`RerollCompositeCommand`/`RerollProvidersCommand`)
> regenerates edit ids and would force an O(n) index rebuild, and every structural edit pays
> O(subtree) registration in `notifyChildAdded/Removed` — unresolved whether read-heavy editor
> usage outweighs that write-side maintenance. Also memory (~40–60 B/node) and thread safety
> (parser thread + EDT). Revisit with a benchmark probe (100k nodes, 10k lookups) before coding.
>
> **Done: bundle sessions drop layer 1 as well — the `EditLinkingSet` is translated from the parse
> `LinkingSet` at conversion time.** Implemented as planned:
> The single conversion point is `JsonTreeConverter.convertRessourceToEditTree` (called per
> resource from `EditBundle.open` / the plain import rails), where the `JsonNode → EditNode`
> walk runs and the parse-side `LinkingSet` (built by `WoodIdFinder` at parse, hanging on
> `JsonResource.getLinkingSet()`) is already complete. Plan:
> 1. *Translate, don't reference:* during the walk keep a transient
>    `IdentityHashMap<JsonNode, EditNodeAbstract>`; afterwards map the parse set entry-wise
>    (`objectIdMap` → `registerObject`, `linkMap` → `registerLink`, reference stubs →
>    `registerLinkReference`), then `resolveLinkTargets()`. Never store a `LinkNodeEntry` or
>    `JsonNode` on the edit layer — `LinkNodeEntry` pins the DOM, which is exactly what the
>    sidecar base removed. Cross-provider keys stay unresolved tree-locally;
>    `EditBundle.resolveLink` keeps the bundle-wide fallback (semantics unchanged).
> 2. *Rescue the remaining layer-1 facts at open time:* sorted synonym list and the dependents
>    graph (`Map<String, Set<String>>`, today read live via `parseBundle.getSortedSynonyms()` /
>    `getParseBundle().getDependents()` in `WoodWindow.propagateChangeOf`) are copied once into
>    an edit-layer bundle graph; reroll applies `relabelSynonym` to it as well. `treesByPath` is
>    keyed by `EditTree.getOriginFile()` instead of `getBaseSnapshot().hasResourceFile()`.
>    Per tree: `providerName`, `originFile`, `importedFingerprint` already live on the edit
>    layer; every tree (bundle included) gets `adoptBaseSnapshotFile` (sidecar) instead of the
>    shared DOM.
> 3. *Drop layer 1:* `EditBundle` keeps no `JsonBundle`; `close()` releases recorders/sidecars
>    only. `EditTree.baseSnapshot = null`, `baseFile` = sidecar; `getBaseSnapshot()` re-parses
>    the sidecar lazily and only transiently for a real W3 merge/diff. The only production
>    `getParseBundle()` caller (`WoodWindow.java:544`) moves to `EditBundle.getDependents(...)`.
> 4. *Unchanged:* edit commands keep maintaining the `EditLinkingSet` incrementally
>    (`registerWoodLinks`/`unregisterWoodLinks`, reroll); `EditBundle.resolveLink` already works
>    purely on edit trees.
> 5. *Pitfalls:* bundle tests that rely on the shared DOM identity must move to sidecar
>    behavior; anything secretly reading layer 1 at runtime surfaces as null — acceptance:
>    after the change no production code calls `getParseBundle()`/`getBaseSnapshot()` outside
>    the lazy merge path, and a test proves "open bundle → baseSnapshot null + baseFile set →
>    resolveLink, dependents, save all work". Cost of the translation step is O(entries) with
>    O(1) lookups, negligible against the conversion walk itself.
>
> Implementation notes (as coded): `JsonTreeConverter.convertRessourceToEditTree` threads a transient
> `IdentityHashMap<JsonNode, EditNodeAbstract>` through the walk (recorded at each EditNode creation)
> and `translateParseLinkingSet` maps parse `objectIdMap`/`linkMap` entries through it
> (`putIfAbsent`, walk registration wins) plus copies the parse `unconnectedSet` as plain strings into
> `EditLinkingSet.unconnectedLinks` — no `LinkNodeEntry`/`JsonNode` is retained. `EditBundle` captures
> `sortedSynonyms` + `dependentsBySynonym` at open, puts every tree (main included) on
> `adoptBaseSnapshotFile` (sidecar), keys `treesByPath` by `EditTree.getOriginFile()`, closes the
> `JsonBundle` in its constructor and keeps no reference; `getParseBundle()` is removed,
> `WoodWindow.propagateChangeOf` uses `EditBundle.getDependents(...)`; `relabelSynonym` relabels the
> captured graph too. `EditTree.hasInMemoryBaseSnapshot()` (never triggers a parse) is the test seam
> for "DOM dropped". Acceptance test `EditBundleNGTest.sessionDropsLayerOneButKeepsSessionTruth`:
> after open every tree has no in-memory base but a sidecar, synonyms/dependents/resolveLink/save all
> work, and `getBaseSnapshot()` still materializes the base lazily for merges. Grep-verified: no
> production caller of `getParseBundle()` remains; `getBaseSnapshot()` outside `merge/` only in
> `EditTree` itself. Known small exception: `EditTree.providersNode` still holds the `_woodProviders`
> JsonNode subtree (needed for the save round-trip) — it pins only that small subtree, not the DOM.
> Suites: wjj 254/254, harness 183/185 (2 known pre-existing), jc 214/214, jce 217/217.

---

## 6. Deliberate non-goals (for now)

- No XMI/XML compatibility layer — JSON is the format; converters can come later via the M2M slot.
- No codegen *for the editor itself* — reflection stays.
- Diagrams are P3: kernel devs first need correct, fast, diffable models; visualization follows.
- The AI harness stays an optional layer on top, never a replacement for deterministic
  validation/queries (see P1).

---

## 7. Sources

- EMF overview (EPL, IBM→Eclipse, XMI, codegen): en.wikipedia.org/wiki/Eclipse_Modeling_Framework
- OMG MOF 2.4.1 Core Specification (EMOF/CMOF): https://www.omg.org/spec/MOF/2.4.1/PDF
- EMF Compare user guide (2/3-way, scopes, filters, git): https://eclipse.dev/emfcompare/documentation/latest/user/user-guide.html
- EMF DiffMerge (change model, policies, undoable merge): https://wiki.eclipse.org/EMF_DiffMerge/
- EMF Transaction (transactions, locks, pre-commit rollback): https://download.eclipse.org/modeling/emf/transaction/javadoc/ and linuxtopia.org EMF Model Transaction guide
- EMF FAQ (proxies, URI schemes, save options): https://wiki.eclipse.org/EMF/FAQ
- Xtext ↔ EMF integration (grammar→Ecore, scoping, serializer): https://help.eclipse.org/latest/topic/org.eclipse.xtext.doc/contents/308_emf_integration.html
- VIATRA / EMF-IncQuery (graph patterns, incremental matches, backwards navigation): http://viatra.inf.mit.bme.hu/node/66 and /node/89
- EMF Forms view model + renderer services: https://eclipsesource.com/blogs/tutorials/how-to-customize-emf-forms/ ; Eclipse Newsletter May 2014 "view modeling vs manual UI"
- EMF Cloud / emfjson-jackson (JSON binding, REST): https://github.com/eclipse-emfcloud/emfjson-jackson ; https://eclipsesource.com/blogs/2020/11/30/emf-json-mapper-at-emf-cloud/
- Sirius (viewpoints ISO 42010, interpreted without codegen, synchronized editors): en.wikipedia.org/wiki/Eclipse_Sirius
- M2M transformation languages (ATL, QVT, Henshin, Epsilon): ATL tutorial (EclipseCon 2008), model-transformation literature
- EMF weaknesses: "Experiences of models@run-time with EMF and CDO" (ResearchGate 2016); "The Problems with Eclipse Modeling Tools" (Queen's University, MODELS'16, research.cs.queensu.ca/home/cordy/Papers/KBDC_MODELS16_Problems.pdf)
- Own code evidence: rewisp source analysis of `D:/git_jsonCasted`, `D:/git_jsonCasted_edit`, `D:/git_WoodJsonJack/src`, `D:/git_jsonCasted_harnes/src` (see §1 for class/method references)
- Projectional editing controlled experiment (Berger, FSE 2016): https://www.cse.chalmers.se/~bergert/paper/2016-fse-projectional.pdf
- "Bidirectionalization for the Common People" (BX lenses, 2025): https://arxiv.org/abs/2502.18954
- "Projectional vs Textual Editors: Closing the Gap for DSLs": https://tomassetti.me/textual-and-projectional-editors-a-gap/
