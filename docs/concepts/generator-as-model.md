# Generator as Model — generator templates as a typed JSON tree (wjj/jc)

## Purpose and scope

This concept defines the **meta-model for generator templates**: a generator is not a text file
(Velocity/FreeMarker/JET) but a **typed, linkable JSON tree** described by its own `JsonModel`,
edited in wjj with the same machinery as any other model instance (validation, undo/redo, diff,
`_woodLink` cross-references). A jc-side engine interprets the tree and emits artifacts.

It complements `artifact-generation.md` (model-first as optional pre-layer, then code-first):
this document specifies *what a generator document looks like*, `artifact-generation.md`
specifies *where it sits in the project pipeline* (prototype bundle → `src-gen/`).

> **Handbook:** for the hands-on "how to author a generator" (structure reference, calculator
> catalog, worked examples, best practices) see `docs/handbooks/generator-modeling.md`.

Scope: the generator meta-model (root construct, scopes, kinds, template nodes), package
resolution via the descriptor repo tree (§7), output semantics, and the comparison with
EMF/Acceleo. Out of scope: the interpreter engine implementation, the Descriptor→`JsonModel`
converter (open item in `artifact-generation.md` §4).

---

## 1. Basic construct

All generator templates — whether in one file or several linked files — share one outer shape:
**iterate the model → switch on artifact kind → one or more ordered generators per kind**.

```
GeneratorSet                      ← root document of a generator JSON
 ├─ imports      : WoodLink[]     ← other generator documents/bundles (overridable)
 ├─ settings     : { targetRoot: "src-gen/", encoding: "UTF-8",
 │                  agentMerge: false,                   ← phase-2 agent for OPEN conflicts (§6.4)
 │                  header: [line, …],                  ← generated-file header (license, AI label); empty = none
 │                  autoImports: true,                   ← import side channel on/off
 │                  llm: { provider, endpoint, model,    ← LLM calculator config; apiKeyEnv = env var NAME only
 │                         temperature, maxTokens, apiKeyEnv } }
 └─ rules[]      : GeneratorRule
     ├─ scope    : ScopeSelector   ← which model elements this rule iterates (default: all OWN types)
     ├─ kind     : TemplateKind    ← the "switch": CLASS | INTERFACE | IMPL | DELEGATE | BUILDER | TEST | SCHEMA | DOC | custom
     │                               default file name per kind: {packagePath}/{simpleName}{kindSuffix}.java (§7)
     └─ generators[] : Generator    ← 1..n, explicit order; file = concatenation of contributions in order
          ├─ mode : OVERWRITE | MERGE  ← §6; which one applies is bound by the model's `generators`
          │                               repo→key map (jc generation-levels.md §2, package-tree.md C5), not chosen here
          ├─ guard : Condition?    ← e.g. only PUBLIC types, only fields annotated @deprecated
          ├─ fileName? : String    ← optional override: emit a separate file instead of a section
          └─ body : TemplateNode  ← template tree: Emit | ForEach | If | Ref
```

Loop/document structure (three levels):

1. **Outer loop** — over the modeled elements. The engine iterates the **own modeled types**, which
   come from the four persisted repo trees of the descriptor (flattened into `describedTypes` on
   load — see §7 and jc `docs/concepts/package-tree.md`); in the code-first case the
   Descriptor→`JsonModel` converter (`artifact-generation.md` §4) unifies the two directions.
   Non-modeled entries of the map (basic/foreign) and EXTERNAL clones are reference-only and are
   never iterated. Per element, **all rules whose scope selector matches** run (one or more).
2. **Document level** — per (element, rule) the engine opens the document (`openDocument`): file name
   from the rule's `fileNamePattern` or the default `{simpleName}{TemplateKinds.defaultSuffix(kind)}`;
   a generator with a `fileName` override opens an additional own document. Fixed skeleton only:
   generated-header + `package …;` + import block (**side channel, auto-collected**). A generator's
   `fileName`-less contributions concatenate in list order into the rule's document.
3. **Inner loops** — inside a generator body, `ForEach` over `fields` / `constructorParams` /
   `enumLiterals` / `supertypes` of the current context (the Acceleo `[for]` equivalent as a tree
   node). `ForEach`/`If` are full nodes with subtrees (`body`, `thenBody`/`elseBody`), so the section
   order inside a document is completely free — field declarations first and getters/setters last,
   or any other arrangement.

**Emit as lines:** `EmitNode.text` is a **list of lines**, emitted joined with `"\n"` (plus a final
newline at document end) — the generated code stays line-readable in the JSON itself.

## 2. Scope selector (what the outer loop iterates)

Default scope: **all own modeled types** (the types hosted in the four repo trees, §7) —
EXTERNAL/DEEP_EXTERNAL clones and non-modeled (basic/foreign) map entries are never regenerated
(rule 4 of `artifact-generation.md`, consistent with the construct guards).

Refinements (combinable filters):

- `visibility = PUBLIC` — only exported types
- `isEnum` — types with non-empty `permittedValues`
- `namePattern` — regex/glob on `simpleName`
- `packagePattern` — only types under matching repo paths (e.g. `de.jare.musterrk.**`)
- `rootOnly` — only the descriptor root type
- `scope = MODEL` — run once per generator set, not per type (aggregator/index files)
- `scope = PACKAGE` — run once per repo node of the four repo trees (for `package-info.java`
  per package, `module-info.java` at the root)
- M1a leaves are reached with `scope = REPO` + `TYPE`: the repo loop iterates the level repos
  (`classesRepo`/`interfacesRepo`/`enumsRepo`/`strategiesRepo`, jc `package-tree.md` C5,
  `generation-levels.md` §2) and the mode is derived from the repo (`modeOfRepoKey`):
  `enumsRepo`/`strategiesRepo` run with `mode = MERGE` (see §6), `classesRepo`/`interfacesRepo`
  with `mode = OVERWRITE` — the level is read from the repo, no leaf annotation, no separate
  STRATEGY/ENUM scope kinds (the `Scope` enum is MODEL/TYPE/PACKAGE/REPO)
- **`scopes` is a scope path, not a single value**: `scopes = [REPO, TYPE]` inserts the repo loop
  as an intermediate frame — the outer loop iterates repo nodes (binding `repo`), and the type
  loop then yields **only the types hosted directly in that repo**. `REPO` as a pure grouping
  frame produces no artifact of its own; only the last scope element runs the rule per element.
  `MODEL`/`TYPE` must be last in the path (they have no children to nest into). Primitives and
  EXTERNAL/DEEP_EXTERNAL types are never iterated — they are not hosted in any repo tree.
  All filters above still apply per type inside the repo loop. Single-scope rules keep working
  (`scope` getter/setter = first path element, default `[TYPE]`).

## 3. Template kind (the switch) and files

`kind` selects the artifact family for one model element. It is an **open switch**: well-known
kinds (`CLASS`, `INTERFACE`, `IMPL`, `DELEGATE`, `BUILDER`, `TEST`, `SCHEMA`, `DOC`) come with a
default `fileName` convention (`{typeName}.java`, `{typeName}Interface.java`, …), but a rule may
use a custom kind string together with an explicit `fileNamePattern` — e.g. `XTest.java` requires
no meta-model change.

Per (type, kind) there are **one or more generators** (ordered). The generated file is the
concatenation of all generator contributions in order (e.g. one generator for fields, one for
methods, both into `X.java`). A generator with a `fileName` override emits its own file instead —
or, with the special target **`fileName = "param:<name>"`** (e.g. `param:userParam88`), an
**internal document**: no file is written, the generator's output is appended to the context
variable `<name>`. That way a generator can collect e.g. a table of contents and a later
generator (or the LLM calculator) consumes it as `${userParam88}` — e.g. as prompt material.

## 4. Multi-file generators and linking

Generators and reusable fragments may be distributed over several JSON documents. Cross-document
references use the existing wood-link mechanism (`"_woodLink": "generatorBundle::42"`), so a
fragment can live in an imported generator bundle. A project-level generator document may
**override** a bundle generator with the same (kind, name) — the EMF genmodel customization
idea, but as data.

Template node `Ref` pulls a fragment by `_woodLink` into the current position.

**Implementation status (jc, `feature/repo-split-four-levels`):** `GeneratorSets.loadForBundle(
bundleFolder, BundleResolver)` reads the bundle's `.woodbundle.json` `imports`, resolves each
through the project's `BundleResolver` and loads the imported bundle's `gen` partition under its
bundle name — own bundle's documents **override** imported ones with the same generator name
(warned in `GenIndex.warnings()`; unresolved imports warn but never block, like bundle import
wiring). The result `GenIndex` carries `setsByName` (keys resolve by `GeneratorSet.name`, also
across imports) and a fragment map: every `_woodDefinitions` entry is built standalone and
registered under `self::id` / `<bundle>::id` / `<fileBase>::id`, so a `RefNode("baseBundle::42")`
in the own bundle pulls a fragment from the base bundle. When an import entry carries a **`key`**
(project-imports.md §4), the imported gen partition is namespaced under the key (`key::id`
fragments). Engine entry point
`GeneratorEngine.generate(descriptor, GenIndex)` wires both. Tests: `GeneratorBundleImportNGTest`
(6, jc 378/378).

## 5. Guards, context and calculators

- Rule-level guard filters the iterated elements (coarse).
- Generator-level guard filters within one (type, kind) (fine, e.g. per field).
- **Conditions** are a boolean tree: `And`/`Or`/`Not` are the structural combinators; the leaves
  are **predicate calculators** from the registry, not dedicated node types:
  - `PredicateCondition { path, calc, value }` — `calc` names a registered `BoolCalculator`; its
    signature decides the semantics: `STR_STR_TO_BOOL` (`EQ NE LT LE GT GE MATCHES CONTAINS`,
    lexicographic), `STR_NUM_TO_BOOL` (`EQ_NUM NE_NUM LT_NUM LE_NUM GT_NUM GE_NUM`, numeric) or
    `STR_TO_BOOL` (`EXISTS` — the calculator resolves the path itself, null = not existing).
  - `ExprCondition { expr }` — expression sugar compiled by the `EXPR` calculator
    (`STRING_TO_BOOL`) into exactly this canonical tree (`ExprParser`, recursive descent:
    `not/!` > `and/&&` > `or/||`, parens, `exists(path)`, `path op literal`). Bare numeric literal
    → `*_NUM` variant, quoted string → lexicographic; `path != null` → EXISTS, `path == null` →
    not EXISTS. So `fields.size`-style paths aside, `type.visibility == PUBLIC && exists(type.fields)`.
  - One evaluation semantics for hand-written trees and expr sugar: `PredicateEval`, used by the
    engine (resolver over the `GenContext`, null-tolerant so EXISTS answers false on unknown
    paths; two-operand predicates still fail loudly on unresolved paths) and by `EXPR` itself.
  - Edit-time check: `GenSetValidator.validate(set)` reports unknown bool calculators,
    wrong-signature predicates and unparseable exprs without running the engine — the
    generator-set analogue of Lane-C descriptor validation; wjj shows the findings as markers.
- Context variables bound during interpretation: `model`, `bundle`, `type`, `kind`, `packagePath`
  (list of repo segments), `simpleName`, `fqn`, `packageDecl`, plus the inner-loop variable (`field`, …).
- **Placeholders** in Emit lines / fileName patterns are `${path}` or a **calculator call**
  `${Name(argExpr)}` — e.g. `get${UpperKebab(field.fieldName)}()`. **Nesting is allowed and
  standard**: the argument is itself a placeholder expression evaluated recursively, innermost
  first — `${UpperKebab(Snake(field.fieldName))}` works (the outer parens are matched greedily, so
  the inner call stays intact as the argument).
- **Calculators** (jc `gen.engine.calc`): a `GenCalculator` declares its *purpose* as its
  signature (`CalculatorSignature`: `STRING_TO_STRING` scalar transform, `SET_TO_SET` opaque set
  transform for op=CALC, `SQL_SET_TO_SET` set transform with a SQL-WHERE query for op=SQL; later
  e.g. `STRING_TO_NUMBER`), so registration can never mismatch signature and implementation; the
  engine checks op↔signature at set evaluation.
  `CalculatorRegistry` maps names (case-insensitive) to calculators; `DefaultCalculators` provides
  the usual string modifiers: `UpperKebab`, `LowerKebab`, `Snake`, `UpperSnake`, `Camel`, `Upper`,
  `Lower`, `Capitalize` — plus **`now`** and **`today`** (STRING_TO_STRING): the input string is a
  `DateTimeFormatter` pattern, optionally with a zone as `<pattern>|<zoneId>`
  (e.g. `${now('yyyy-MM-dd HH:mm|Europe/Berlin')}`); without `|` the system default zone is used.
  `${...}` placeholders also accept quoted string literals directly (`${now('yyyy-MM-dd')}`);
  invalid pattern or zone → `GenException`. Unknown calculator name or signature mismatch → `GenException`.
  Whitebox rule holds: templates reference only *names* of code-side registered calculators,
  never classes.
- **Custom sets** (`SetDefNode` on a rule, field `sets[]`): `customSet42` with `elementType`
  (every set is really a `Set<T>`), `source` (path of another set, e.g. `fields`) and
  `op = CALC | SQL` with `query` (CALC: set-calculator name; SQL: `WHERE <terms>` with
  `path op literal [AND …]`, ops `= != < <= > >= matches contains`, mapped onto the condition
  evaluation). Set calculators carry signature `SET_TO_SET` with in/out element type; the engine
  checks in-type against the source set's element type. `ForEach` resolves custom set names first,
  then collection paths; the loop variable gets the declared element type, and items are checked
  against it at generation time (descriptor-driven type safety).
- **User params** (`ParamDefNode` on a rule, field `params[]`): `userParam101 = "<a string>"` —
  the value is a template string evaluated **exactly like an Emit line**: literal text components
  plus `${...}` placeholders with nested calculator calls (`"impl-${Snake(simpleName)}-v1"`,
  `"${userParam101}-${UpperKebab(Snake(simpleName))}"`). Params are evaluated in list order after
  the sets, and each result is bound into the rule context under its name, so templates reference
  it as `${userParam101}`. A later param may reference an earlier one. The name must be a plain
  identifier (no dots — dot-paths are context navigation), otherwise `GenException`. Referencing
  `${userParam101}` in an Emit line still triggers the import side channel on the resolved value.
- **Imports are a side channel, not hand-written**: because the engine knows the model, referenced
  `JsonType`s are collected automatically into the import block (unlike MTL, where imports are
  emitted manually).

## 6. Output semantics — `mode` per generator (jc `generation-levels.md`)

One template language, two modes. **Which mode applies to which model elements is decided by the
model, not by the template:** the model/descriptor carries a **`generators` repo→key map**
(`generation-levels.md` §2) — `{ target: CLASSES|INTERFACES|STRATEGIES|ENUMS, key: "<genSetKey>" }` —
binding each map to a generator set of the bundle; hard-validated bundle-wide (jc `validation.md`
§8: key resolves, M2 targets → `mode=OVERWRITE` + TYPE/CLASS scope, M1a targets → `mode=MERGE` +
scope REPO + `modeOfRepoKey`; no STRATEGY/ENUM scope kinds — see §9), one key never serves both levels — one file, one owner). Default without the
list: classes/interfaces → built-in M2 generator, strategies/enums → built-in M1a generator.

### 6.1 `mode = OVERWRITE` (M2: `classes`/`interfaces`, incl. the calculator interface)

`targetRoot` (default `src-gen/`) is **overwritten wholesale** on regeneration — deterministic
order, idempotent, no merge, no user-code-blocks. The M2 side defines the *structure* (POJOs, the
calculator interface, dispatch/registration); user code never lives here.

### 6.2 `mode = MERGE` (M1a: `strategies`/`enums` — the user edits these files directly)

Per target file a three-way **structured merge** (no text merge, no marker annotations):

- `base` = **sidecar** `.gen/<file>.base` — snapshot of the last generator emission for that file,
  stored in the bundle (gen partition / BAK), never inside the code. No `@generated` control
  markers — `@generated` is allowed **only as doc notation** in the generated header.
- `ours` = newly generated content, `theirs` = current file with user edits (strategy classes with
  `implements <M2 interface>` + user methods, enums with entries + user methods).
- Parse all three with the jc **lite Java parser** (`de.jare.javaparser.lite`, implemented in jc —
  AST; member matching by signature: class/method incl. parameter types/field/enum constant, not by
  text position; bodies compare whitespace-insensitively). Write back with `JavaLitePrinter`:
  declaration formatting is normalized, method bodies (`bodyRaw`) and leading comments survive
  verbatim. (Deviation from the original JavaParser + `LexicalPreservingPrinter` plan — our own
  parser keeps the whitebox/offline property and no new dependency.)
- Implementation (phase 1, deterministic): `de.jare.jsoncasted.gen.engine.MergeEngine` (file level:
  sidecar, abort policy, atomic write, `GenRunReport`) + `de.jare.javaparser.lite.merge.LiteThreeWayMerger`
  (tree level) + `LiteStructuralDiff` (2-way diff, feeds this diff view via the lite JSON trees);
  `GeneratorEngine.write` routes MERGE artifacts here and NEVER plain-overwrites; WHOLESALE clear
  skips merge target paths. Sidecar default: `<targetRoot>/../.gen`. Tests: `MergeEngineNGTest`,
  `LiteThreeWayMergerNGTest`, `LiteStructuralDiffNGTest` (jc).
- Merge rules: member added by gen → insert; removed by gen and untouched by user → remove;
  signature changed by gen + user body unchanged → take gen; body changed by both → **conflict**:
  default **keep user** + report entry, or mark `OPEN` when `settings.agentMerge = true`.
- **Crash regions (ErrorNode), finding 2026-12-23:** `LiteThreeWayMerger`/`LiteStructuralDiff`
  did not know `ErrorNode` at all, and `MergeEngine` skipped the WHOLE file when `theirs` had any
  error node. New policy (branch `feature/merge-phase2-errornodes`): member-wise merge — members
  whose extent overlaps an error offset are **pinned to theirs verbatim** (never touched by gen),
  parseable members merge normally. `LiteDiagnostics` maps each `ErrorNode.offset`
  (`LiteCompilationUnit.errors`, `TypeDecl.errors`) onto the member key via the existing offsets
  (`FieldDecl.offset`, `TypeDecl.bodyStart/bodyEnd`, `MethodDecl.bodyStart/bodyEnd`) and reports
  **which nodes crash and which don't** — consumable by the phase-2 agent and by wjj markers.
- Write atomically (temp file + move, cf. harness `AtomicFileWrite`); on success the sidecar is
  updated to the new `ours`.

### 6.3 Abort policy and run report (per file, never a global hard stop)

- `theirs` unparseable → skip file, keep old content, ERROR in the run report + wjj validation
  marker on the generator node.
- No sidecar and file exists → **additive-only fallback**: insert missing members, never
  delete/overwrite (2-way structured diff).
- Merge result unparseable → abort file, keep old, ERROR with the conflict list. The generator
  **never leaves non-compilable code behind**.
- Run report = one JSON per run (`GenRunReport.toJson`, also collectable as internal document
  `param:genReport`): per file status `OK | OK_ADDITIVE | CREATED | ERROR` + mode + conflicts +
  sidecar flag — rendered as markers in wjj and consumable by the phase-2 agent.

### 6.4 Phase-2 agent (optional) and external tools

The deterministic merge (§6.2/§6.3) always runs first and guarantees a compilable result. Only
`OPEN` conflicts go to an agent when **`settings.agentMerge = true`**: a WoodHarness quest
(jsonCasted_harnes — host-agnostic, depends only on jc, local Ollama via the LLM calculator
channel) operating on base/ours/theirs with full trace (`calls[]`), result shown as a **diff in the
existing wjj diff view** before anything is written. External structured-merge tools
(Mergiraf/Spork/s3m/IntelliMerge, GumTree-based) are options for the agent's toolbox and as a
**git merge driver** for generated files; the deterministic core stays our own lite-parser merge.
Small per-region decisions can also be made inline by the existing `${LLM(system,user)}`
calculator (`STR_STR_TO_STR`) without a full quest.

Phase-2 building blocks (branch `feature/merge-phase2-errornodes`, analysis 2026-12-23):
(a) `agentMerge` as a real field on `GeneratorSettings` + `GeneratorSetDefinition`;
(b) jc-side whitebox SPI `MergeAgent` (registered like `LlmBackend`): MergeEngine calls it per file
with base/ours/theirs + OPEN conflicts + run report, verifies the agent result by re-parsing, and
only then updates the sidecar — the "never leave uncompilable code" guarantee stays;
(c) `LiteDiagnostics` in jc lite: error offset → member key (crash map, see §6.2);
(d) merger policy for crash regions: error-overlapping members pinned to theirs;
(e) harness loop **`merge`** (NOT the default `main`) in `harnes/assets/harness/harness-model.json`
with quests parse → diagnose (conflicts + crash map) → decide → apply → verify, CATCH items,
stagnation guard; task payload = file paths + conflicts + diagnostics JSON;
(f) harnes implements the jc SPI (harnes depends on jc, never the reverse) and builds the task;
(g) wjj: `HarnessController.installMergeAgent(projectRoot)` wires jc + harnes as composition root
(`MergeEngine.setMergeAgent(HarnessMergeAgent.install(projectRoot))`); OPEN conflicts become the
`gen.merge.agent` INFO marker of the `GenRunReport`.

**Implemented (branch `feature/merge-phase2-errornodes`, decisions 2026-12-23):**
(a) `settings.agentMerge` (default false) is a real model field; (b) jc SPI `MergeAgent` +
`MergeAgentRequest`, registered via `MergeEngine.setMergeAgent` (whitebox, like `LlmBackend`) —
dependency direction stays **jc ← harnes ← wjj**, wjj wires them; jc never calls harnes.
MergeEngine marks all non-CRASH_REGION conflicts `OPEN`, calls the agent per file, re-parses the
agent result and only then writes (`OK_AGENT`) and updates the sidecar; null/exception/unparseable →
deterministic KEEP_USER result. (e) harnes loop **`merge`** = START abort → EXECUTE `merge.diagnose`
(builds one conflict card per OPEN conflict from the `merge.*` WorkCache payload, steers a
**`merge.triage`** (scoring LLM) decides per card full-vs-sig body context (outlines always travel, no size gate; failure = all-full), then a
**LoopSplit with subloop `merge_card` — one child per conflict, pro-conflict not batch**) → EXECUTE
`merge.apply` (deterministic graft: KEEP_OURS grafts the generated member, **COMBINE grafts the
agent's free `mergedText`** parsed as a wrapped member, KEEP_THEIRS keeps the user member) → optional **`merge.repair`** (AI, only when signatures changed base→ours: full-class context as signatures-only outlines + memberEdits grafted call-site fixes) → EXECUTE
`merge.verify` (re-parse; DOMAIN → CATCH) → CATCH `merge.fallback` (card loop: default KEEP_THEIRS
decision; file loop: `merge.result` = deterministic `mergedSoFar`) → CLOSE. `merge_card` = abort →
`merge.decide` (AI, strict JSON `{resolution: KEEP_THEIRS|KEEP_OURS|COMBINE, mergedText?, reason}`,
model `nemotron3:33b`, purpose investigation — the 12B floor `Modelclass.MIN_LLM_SIZE_B` applies to
scoring/evaluation models) → CATCH fallback. (f) `HarnessMergeAgent` transports the
`MergeAgentRequest` as `merge.*` WorkCache keys into `runTask("MERGE_FILE", …, "merge", payload)`
and reads back `merge.result`. Verification is **twice**: in-loop (`merge.verify`) and in jc
(MergeEngine re-parse) — never uncompilable code. Research note: Merge-Bench (arXiv 2605.25890)
shows even 14B models resolve <60% of real conflicts correctly, and the calibrated LLM-as-Judge
evaluation (arXiv 2607.27674) needs a structural-validity check — exactly why the deterministic merge
runs first, only OPEN goes to the agent, and every agent output is re-parsed before writing.

### 6.5 Output location and header

- In a wjj project the output lands in the existing **`gen` partition** (`project-view.md`:
  output of a generator, default `readonly`) — the concept plugs into the project layer seamlessly;
  the sidecars live in `.gen/` next to it.
- Generated files carry a generated-header marker (`settings.header[]`; **doc notation only** —
  never merge control).

## 7. Packages — input from the jc repo tree

Package information is **not** parsed out of `typeName` strings — it comes from the persisted repo
trees of the descriptor, decided in jc `docs/concepts/package-tree.md` (variant **C5**):

- The descriptor file carries **four repo nodes** (`JsonRepo`-typed), 1:1 with the level maps:
  `classesRepo`, `interfacesRepo`, `enumsRepo`, `strategiesRepo` (no legacy `rootRepo` — removed). `repoName` is one package segment, the root may be `""` (default package),
  `subRepos` nest deeper segments, `contents` hosts the `JsonTypeDescriptor` leaves. Leaves store
  the **simple name**; the in-memory `typeName` is the FQN = `repoPath + "." + simpleName`.
- Read transform (jc): flatten each repo → its map (`classes`/`interfaces`/`enums`/`strategies`);
  `describedTypes` stays the complete in-memory cache. Write transform (`describe()`): classify
  each OWN type (strategy marker / `permittedValues` / `implementors` / else) into its repo and
  group by FQN package prefix into the nested tree. The generator consumes the flattened view.
- Per iterated type the generator resolves: `packagePath` (list of segments), `simpleName`,
  `fqn`, plus the **level from the repo** (`classesRepo`/`interfacesRepo` → M2/OVERWRITE,
  `enumsRepo`/`strategiesRepo` → M1a/MERGE, §6). Output file =
  `{targetRoot}/{packagePath as directories}/{simpleName}{kindSuffix}.java`.
- `scope = PACKAGE` iterates the repo nodes of **all four repos, deduplicated by package path** →
  `package-info.java` once per package (a package may occur in several repos), `module-info.java`
  at the root.
- **Classification** (who is iterated/generated at all):

  | Category | Recognition | Generated? |
  |---|---|---|
  | basic / primitive (`String`, `int`, `Double`…) | name in `JsonModel.addBasicModel()` set, `primitive` flag | never — referenced only |
  | foreign (Swing, AWT, java.lang classes) | `origin` EXTERNAL/DEEP_EXTERNAL — imported from a separate model | never — referenced only |
  | own types in `classesRepo`/`interfacesRepo` | `origin` OWN | yes — **OVERWRITE** (M2) |
  | own types in `enumsRepo`/`strategiesRepo` | `origin` OWN | yes — **MERGE** (M1a, §6.2) |

- **Ownership decision** (jc `docs/concepts/package-tree.md` §3.5): own vs. foreign is decided by
  `origin` (model imports), **no `basePackage`**. A model reflecting Swing/AWT directly is
  code-first-only (deserialization/config); model-first + codegen needs foreign UI types in a
  separate imported model. A Font/Color defined in the own model is OWN and **will be generated** —
  the user's mistake (optional validator warning on OWN `java.*`/`javax.*` types).

## 8. Comparison with EMF/Acceleo

| Aspect | EMF genmodel + JET | Acceleo (OMG MTL) | generator-as-model (this concept) |
|---|---|---|---|
| Template format | JET: XML AST; genmodel: XMI decorator model | `.mtl` = Ecore model (AST in Eclipse editor) | typed JSON tree, edited in wjj |
| Loop over model | generator iterates GenClass/GenFeature | `[for …]` over OCL model navigation | rule scope (outer) + `ForEach` nodes (inner) |
| Per-element artifact switch | GenClass properties (interface/impl flags) | `[template]` per metaclass + `[file]` blocks | `kind` switch + ordered generator list |
| Customization | edit `.genmodel` (XMI/UI) or dynamic templates dir | override modules/templates | override via linked generator documents (`_woodLink`) |
| Merge behavior | user-code protected regions (`@generated`) | user code blocks | `mode=OVERWRITE` wholesale; `mode=MERGE` = structured 3-way AST merge with sidecar base, conflicts reported (jc `generation-levels.md` §4) |
| Validation/typing of templates | XMI schema | MTL metamodel | `JsonModel` of the generator itself: validation, links, undo, diff, git-friendly |

EMF's genmodel already embodies the same shape: a decorator model that decides per class *which*
artifacts are generated and *how* (GenClass flags) — we replace XMI/XML with JSON and make the
"which/how" editable in the same wjj editor as everything else.

## 9. Open items

- [x] **LLM calculator** (decision from the review, §5): signature **`STR_STR_TO_STR`** —
      `${LLM(systemPrompt, userPrompt)}`; multi-arg `${Name(a, b)}` placeholders (top-level comma
      split, each argument recursively evaluated — nested calls and quoted literals work).
      `BiStringCalculator` + registry section; `LlmCalculator` (name `LLM`) delegates to a
      code-side `LlmBackend` — default `OllamaLlmBackend`, **wire-compatible with the harness**
      (jsonCasted_harnes `OllamaProvider`): `POST <endpoint>/api/chat` (default http://localhost:11434)
      with `messages:[system?, user]`, `stream:false`, `options.temperature/num_predict`, answer
      = `message.content`; health probe `GET /api/tags`. The transport is **not** re-implemented:
      shared jc `de.jare.jsonpost` service methods (`PostJsonClient.chatText/probe/authHeaderFromEnv`,
      typed `PostChatRequest.options` via `PostChatOptions`, request-side classes now
      `withSkippingNulls` so the typed path posts the same body as the harness raw path; JSON
      escaping lives in jc `tools.SimpleStringSplitter.mask/unmask`). Deliberate difference: no
      `"format":"json"` pin (harness needs strict JSON, the generator wants prose). `apiKeyEnv`
      is read from env at runtime, never in JSON; local Ollama keeps whitebox/offline.
      Config = `settings.llm` (`LlmConfig`), injected per run by the engine; using `LLM` without it
      → `GenException`. **DOC-only guard**: engine rejects `${LLM(...)}` in non-DOC kinds unless
      `allowLlm=true` on the generator; `GenSetValidator` reports the same plus unknown
      calculators, wrong arity and condition/set calculators misused in `${...}`. Engine exposes
      `llm`/`llmModel`/`llmProvider` context vars for provenance headers; `settings.header[]` and
      `settings.autoImports` replace the formerly hardcoded header/import behavior. Internal
      documents (`param:userParam88`) collect prompt material. Tests: `CalculatorNGTest`
      (multi-arg, mock backend, DOC-guard, no-config, validator).
- [x] **Generation-level model shape** (jc `generation-levels.md`, package-tree.md C5 — done on
      `feature/repo-split-four-levels`): four repo trees, scope REPO iterates the level repos (mode from
      `modeOfRepoKey`), `generators` repo→key map, level read from the repo, PACKAGE dedup, cross-repo rename.
- [x] **Generator key resolution by name** (jc `generation-levels.md` §2 — done on
      `feature/repo-split-four-levels`): `generators` values are `GeneratorSet.name` keys, resolved
      via `GeneratorSets` against the bundle's `gen` partition (never file names; unknown/duplicate
      keys → `GenException`); `GeneratorEngine.generate(descriptor, keyResolver)` dispatches per
      level repo and derives WHOLESALE vs MERGE from the repo (`modeOfRepoKey`) — M1a repos are
      and tags the artifacts (`GenArtifact.mode`) — M1a artifacts are written by the
      MergeEngine three-way merge. Tests: `GeneratorKeyWiringNGTest`.
- [x] **MERGE engine, phase 1 (deterministic)** (specified in §6.2–§6.3): implemented in jc —
      `gen.engine.MergeEngine` (sidecar `.gen/<file>.base`, abort policy, atomic write,
      `GenRunReport`) + `javaparser.lite.merge.LiteThreeWayMerger`/`LiteStructuralDiff` (signature-level
      3-way/2-way on lite parse trees). `GenArtifact.mode` is derived from the level repo
      (`modeOfRepoKey`), `GeneratorEngine.write` routes MERGE to the merge engine (never plain
      overwrite; WHOLESALE clear skips merge targets). Display layer also done: `GenRunReport.toMarkers()`
      (codes `gen.merge.error`/`gen.merge.conflict`/`gen.merge.additive`) rendered in wjj by
      `GenMergeMarkers` (search-results view anchored on gen-partition nodes); `GeneratorEngine.getLastRunReport()`
      exposes the report as `param:genReport` material. The wjj Java diff view runs on the jc
      `DifferableNode` adapter `javaparser.lite.merge.LiteDiffNode`/`LiteDiffTrees` + wjj `LiteJavaDiff`
      (lite unit → JSON via `LiteParseModelDefinition` → `EditTree` → `DiffViewController`).
      Still open: phase-2 harness agent for OPEN conflicts (`settings.agentMerge`) — branch
      `feature/merge-phase2-errornodes`, building blocks (a)–(g) in §6.4; first step is the
      ErrorNode finding in §6.2 (crash regions / `LiteDiagnostics`).
      Lane-C structural rules for the `generators` map: `GeneratorLevelRulesValidator` (unknown repo
      key, blank key, one key serving both levels → ERROR).
- [ ] Draft overwrite mode for LLM artifacts (LLM output is non-deterministic even at
      temperature=0 on hosted APIs; self-hosted batch-invariant kernels only reduce variance):
      DOC artifacts from `${LLM(...)}` should not be WHOLESALE-regenerated but committed as drafts
      for human review, with model+version+prompt hash+timestamp and a machine-readable
      "AI-generated" label in the header (EU AI Act Art. 50).

- [x] Generator meta-model as jc definitions: `de.jare.jsoncasted.gen` in jc — POJOs
      (`GeneratorSet` root, `GeneratorRule`, `Generator`, `GeneratorSettings`, `ScopeSelector`)
      + interface trees `TemplateNode` (Emit/ForEach/If/Ref) and `Condition`
      (And/Or/Not/Predicate/Expr) + enums (`Scope`, `CompareOp` as literal source of the default bool calculators, `OverwriteMode`) + `TemplateKinds`
      constants, bootstrapped in `GeneratorSetDefinition` (casting ALWAYS_CLASS_DEF for the interface
      hierarchies, wood id NECESSARY for `_woodLink` imports/refs). Roundtrip test
      `GeneratorSetDefinitionNGTest` (jc 311/311). The definition's own model passes the
      Lane-A reflection validators cleanly.
- [x] Interpreter engine in jc: `de.jare.jsoncasted.gen.engine.GeneratorEngine` — walks
      `GeneratorSet → rules → generators → template tree` against the descriptor
      (`GenContext` stack with `model/type/kind/packagePath/simpleName/fqn/packageDecl` + loop
      vars; `${path}` interpolation; And/Or/Not/Predicate/Expr conditions (bool calculators + EXPR sugar); Emit as line list joined
      with `\n`; ForEach inner loops; If then/else; Ref via fragment map with cycle detection;
      documents per (element, rule) with `fileName`/`fileNamePattern` overrides; packages from the four repo trees). Tests: `GeneratorEngineNGTest` (7 cases incl. wholesale write + determinism).
- [x] **wjj run entry points** (branch `feature/generator-run-ui`): Bundle menu → "Generate from
      Active Bundle..." (`JackMainActions.generateActiveBundle`, active tab file = bundle main →
      bundle dir) and project-sidebar bundle popup → "Generate from bundle..."
      (`ProjectSidebar` → `GeneratorRunAction.runForBundle`); both build `GenService.GenOptions`
      below the bundle dir, install the harness merge agent via `HarnessController.installMergeAgent`
      (composition root) and run `GenService.runGen` on a SwingWorker; the combined `GenRunReport`
      is shown as a per-file summary dialog, failures as error dialog.
- [x] **Per-run parameterization** (same branch + jc `00ac701`): `GenService.GenOptions` gained
      `modelFileName` (override of the bundle main's `_woodModel`), `generatorKeyOverrides` and
      `onlyKeys`; `GeneratorEngine.generate` overloads apply them per level repo. Persisted,
      repeatable runs live in the bundle descriptor as `genRuns[]` (`GenRunProfile`: name, model,
      keys[], onlyKeys[], agentMerge) — applied by wjj's run dialog (profile dropdown + key
      checkboxes + model combo, last selection remembered in `.wood/genrun.properties`),
      by the maven plugin (`-Djsoncasted.profile/-Djsoncasted.generators/-Djsoncasted.model`) and by
      `GenService.runGenProfile`. jc tests: `GenRunProfileNGTest` (onlyKeys restriction, key
      rebinding, model override, profile roundtrip/apply).
- [x] Import collection side channel: resolved values that are FQNs of other own types in a
      different package land automatically in the document's import block.
- [x] Calculators + custom sets (implemented in jc `gen.engine.calc`): `CalculatorSignature`
      (purpose recorded on the calculator: STRING_TO_STRING, SET_TO_SET), `CalculatorRegistry`
      (name → calculator, string + set section), `DefaultCalculators` (UpperKebab/LowerKebab/Snake/
      UpperSnake/Camel/Upper/Lower/Capitalize + set calculator `SQL` evaluating `WHERE <terms>`),
      `${Name(argPath)}` calls in placeholders with signature check, `SetDefNode` on rules
      (`sets[]`) with `elementType` (Set&lt;T&gt; type safety: in-type check + item instance check),
      ForEach over custom set names with loop var derived from the element type
      (JsonFieldDescriptor → `field`). Nested calculator calls `${Calc1(Calc2(path))}` are
      standard (argument evaluated recursively, innermost first; outer parens matched greedily).
      `ParamDefNode` on rules (`params[]`, userParam): value is a template string evaluated like
      an Emit line, result bound as `${name}`; params evaluated in order, later may reference
      earlier; name must be a plain identifier. Tests: `CalculatorNGTest`.
- [x] Conditions as calculator leaves: `Condition` = `And`/`Or`/`Not` combinators +
      `PredicateCondition {path, calc, value}` + `ExprCondition {expr}`; `CompareCondition`/
      `ExistsCondition` removed. `BoolCalculator` + signatures `STR_TO_BOOL`, `STR_STR_TO_BOOL`
      (lexicographic), `STR_NUM_TO_BOOL` (numeric), `STRING_TO_BOOL` (EXPR) in
      `CalculatorRegistry`/`CalculatorSignature`; `DefaultBoolCalculators` registers `EXISTS`,
      all `CompareOp`s as string predicates + `*_NUM` numeric variants, and `EXPR`.
      `ExprParser` compiles expr strings to the canonical tree (bare numeric literal → `*_NUM`,
      quoted → lexicographic, `!= null` → EXISTS, `== null` → not EXISTS). One semantics via
      `PredicateEval` (engine + EXPR share it; EXISTS answers false on unknown paths).
      Edit-time: `GenSetValidator`. Tests: `CalculatorNGTest` (predicate/exists/expr/num-vs-lex/
      null-mapping/validator).
- [x] Date/time calculators `now` / `today` (STRING_TO_STRING): input = DateTimeFormatter
      pattern, optional `|<zoneId>` suffix, default system zone; quoted literals allowed directly
      in `${...}`. Tests: `CalculatorNGTest.nowAndTodayFormatWithPatternAndZone`.
- [x] Scope path (`ScopeSelector.scopes[]`): `[REPO, TYPE]` inserts the repo loop as an
      intermediate frame — the type loop then yields only the types hosted directly in the
      current repo (primitives/externals never iterated); `MODEL`/`TYPE` must be last; single
      `scope` remains as first-element convenience. `PACKAGE` still emits package-info/module-info
      (only when the element itself is a repo). Tests: `GeneratorEngineNGTest.repoTypeScopeChainIteratesTypesPerRepo`.
- [x] **DEPSORT set op** (`SetDefNode.op = DEPSORT`, SET_TO_SET as a node, not a `${...}` calculator):
      orders a source set by a dependency relation. `searchGetter` names each element — a nested bean
      path with optional index suffix (`[0]`, `[-1]` = last), must resolve unambiguously (no implicit
      collection iteration), blank = the element itself is the key. `dependencies[]` lists dot-paths
      (e.g. `["fields.typeName", "constructorParams.typeName"]`); intermediate collections/arrays are
      iterated, entries are additive; resolved names outside the input set are dropped (the input set is
      also the search set, so external hits cannot exist). `depth(x) = 0` without in-set deps, else
      `1 + max(depth(deps))`. `sortMode` ASC (default: independent/depth-0 first) or DESC orders
      siblings by subtree depth (input order = stable tie-break); `traversal` POST (default, deps before
      node) or PRE; `onCycle` ERROR (default, GenException naming the cycle) or IGNORE (cut edge +
      warning, exposed via `GeneratorEngine.getSetWarnings()`). Implemented in jc
      `gen.engine.DepSort`, wired in `evaluateSets`, fields on the `SetDefNode` definition, checked by
      `GenSetValidator`. Tests: `DepSortNGTest` (11 cases: PRE/POST, ASC/DESC siblings, additive
      constructorParams, external names dropped, `tags[-1]`/`tags[0]` index paths, blank searchGetter,
      cycle ERROR/IGNORE, duplicate names, engine-level ForEach over the sorted set, validator).
- [x] Internal documents: `fileName = "param:<name>"` appends the generator output to the
      context variable `<name>` instead of writing a file — e.g. collect a TOC into
      `userParam88`, later consumed as `${userParam88}` (prompt material for an LLM calculator).
      Validator checks the `param:` target is a plain identifier. Tests: `GeneratorEngineNGTest.internalDocumentViaParamCollectsIntoContextVariable`.
- [ ] Descriptor→`JsonModel` converter (`artifact-generation.md` §4) so the outer loop works
      identically in model-first and code-first.
- [ ] Override resolution for linked generator documents (project overrides bundle).
- [ ] Package resolution is specified in §7 (input: jc `docs/concepts/package-tree.md`, variant C5);
      still open there: `basePackage`
      placement, legacy-file migration, wjj model-editor retarget to the tree.

## References (research & standards) — model-to-text / template engines

- Syriani et al., "Systematic Mapping Study of Template-based Code Generation": https://arxiv.org/abs/1703.06353
- "Comparison of the expressiveness and performance of template-based code generation tools" (SLE 2017): https://dl.acm.org/doi/10.1145/3136014.3136021
- OMG MOF Model-to-Text (MTL) — Acceleo reference implementation: https://www.omg.org/spec/MOFM2T/ ; https://github.com/eclipse-acceleo/acceleo
- Eclipse JET (Java Emitter Templates): https://eclipse.dev/emf/ (JET project)
