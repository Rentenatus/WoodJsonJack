# Artifact Generation Concept (WoodJsonJack) — model-first as an optional pre-layer, then code-first

## Purpose and scope

This concept resolves the apparent contradiction between **code-first** and **model-first** usage of
jsonCasted/jsonCasted_edit/WoodJsonJack: they are not alternative modes of one project, they are
**stages of one pipeline**. Model-first is an optional pre-layer that generates Java structure from a
modeled description; from the generated code on, the project is code-first (Java classes are the
truth, JSON files are the configuration layer).

Scope: the pivot `JsonModel`/`JsonClass` ↔ `JsonModelDescriptor`, the bundle layout for mixed
projects, and the artifact generators. Out of scope: editing itself (see `model-editor.md`), bundle
import wiring (see `project-imports.md`), model-level imports of PUBLIC types (see jc
`docs/concepts/dependent-models.md` §11).

Reference point: EMF's genmodel code generation (Acceleo/JET) is the artifact-generation equivalent —
but in our stack generation is **optional and one-way**, never required for editing
(`model-editor.md` §3.1: "no codegen for editing" — the editor works directly on descriptors).

---

## 1. The pivot: JsonModel ↔ JsonModelDescriptor

Both directions hang off the same pair:

- **Code-first direction (exists today):** Java POJOs → `JsonModel.newJsonReflect(X.class)` →
  `JsonModel` → `describe()` → `model.json`. The description file is a **derived artifact**
  (schema + validation + editor display of the config layer). Instance JSONs (harness config,
  adventure-game savegames) are the actual domain data.
- **Model-first direction (editing exists today, generation is the open part):** `model.json` is the
  **truth**, edited in the wjj model editor. The edit layer runs directly on descriptors
  (`EditTree.rootType` is a `JsonTypeDescriptor`) — no POJOs and no recompile needed for editing.
  Artifact generation then produces Java from the description: `model.json` → `src-gen/java/…`
  POJOs → compile → from here the project is code-first.

So the modes complement each other:

```
Prototyp bundle (model-first)              Config bundle (code-first)
─────────────────────────────              ─────────────────────────
model.json ──► codegen ──► src-gen/        (generated POJOs, compiled)
   ▲   (edited in wjj)            │               │ newJsonReflect
   └──── describe() ◄─────────────┘               ▼
   roundtrip invariant                        JsonModel ──► schema/validation
                                                   │
                                           instance JSONs (tarif.json, rk_seed.json …)
                                           ← edited in wjj; this is the domain layer
```

## 2. One project, two bundles

A mixed project splits the two stages into two bundles (see `project-view.md`,
`project-imports.md`):

- **Prototype bundle** (`mode: "model-first"`): carries the `*_model.json` files (protected,
  read-only in the UI). This is where structure is modeled in wjj. Per jc
  `generation-levels.md` / package-tree.md C5 a model file carries the four repos
  (`classesRepo`/`interfacesRepo`/`enumsRepo`/`strategiesRepo`) — generated M2 OVERWRITE, M1a
  MERGE; a bundle may alternatively split them into separate M2/M1a model files.)
- **Config bundle** (`mode: "code-first"`): imports the prototype bundle
  (`"imports": [{"bundle": "prototypBundle", "path": "../prototypBundle"}]`) and carries the instance
  JSONs, which reference the model via `_woodModel` and cross-bundle links
  (`"_woodLink": "prototypBundle::42"`). The model file there is derived/protected — editing happens
  on the instances. This is **M1b**: settings are deserialized at runtime, never generated.

The `mode` flag is a proposal for the bundle descriptor (`.woodbundle.json`); it tells wjj whether a
bundle's `model.json` is editable truth (model-first) or a generated artifact (code-first).

## 3. Governance rules (so the chain does not split)

1. **One truth per direction:** in a model-first bundle, structure is edited only in wjj /
   `model.json` — never in `src-gen` (generated, overwritten on regeneration). In a code-first
   bundle, POJOs are not hand-edited against the schema; instance changes go through the JSONs.
2. **`src-gen` is never hand-maintained** — it is regenerated from the description (EMF genmodel
   discipline: generated code is not edited).
3. **Roundtrip invariant as a test:** POJOs from `src-gen` → `newJsonReflect` → `describe()` must
   reproduce the original `model.json`. This proves both directions describe the same structure and
   is the acceptance test for the codegen.
4. **EXTERNAL types are not regenerated:** with model imports (jc `dependent-models.md` §11) the
   description contains EXTERNAL/DEEP_EXTERNAL clones; codegen emits OWN types only and references
   the imported model's artifacts for EXTERNAL ones (consistent with the construct-guards: external
   clones are linked, never built).

## 4. Open items / plan

- [~] **Descriptor → JsonModel converter (jc):** read rail + facade DONE on jc
  `feature/descriptor-to-jsonmodel` (`JsonModelDescriptorReader.read` = model-bound load of
  `*_model.json`, `GeneratorSets.loadFile` = single generator json → GenIndex, `gen.engine.GenFacade`
  = steps read→load→generate→write; engine gap fixed: `${modelName}` context var at MODEL scope).
  Still open: the actual descriptor→JsonModel mapping (runtime cast without definition classes).
- [x] **Descriptor → ONE model file (jc, `feature/descriptor-to-jsonmodel`):** the model-first
  deliverable is a single `*Definition.java` (`implements JsonItemDefinition`, cf.
  `de.jare.jsonconfig.def.JsonConfigDefinition`), NOT POJOs. Generator = one rule kind
  `DEFINITION` at MODEL scope with `fileNamePattern = "${defClassName}.java"` (defPackage/defClassName
  as `params[]` userParams), types looped via the new `types` context set (own generatable types,
  bound in `baseContext` — fixes the former `describedTypes` gap) ordered dependency-first by
  **DEPSORT** (`searchGetter=typeName`, `dependencies=[fields.typeName, constructorParams.typeName]`);
  per type `newJsonEnumByName` when `permittedValues` NONEMPTY else `newJsonReflect`, per field
  `addField(name, model.getJsonClass(typeName) [, JsonCollectionType.X] [, getter, setter])`.
  New calculators: `SimpleName`, `VarName` (raw-string, no word splitting), `NONEMPTY` (STR_TO_BOOL
  on collection/map/array/string). `settings.autoImports=false` on the definition set, because the
  file carries its own import block after the package line. Test
  `ModelRoundtripLoopNGTest.definitionGeneratorProducesExactlyOneCompilableModelFile`: exactly one
  artifact, and the generated `JsonConfigDefinition.java` **compiles** against the existing code-first
  POJOs.
- [ ] **Descriptor → JsonModel converter (jc):** build a `JsonModel` from a `JsonModelDescriptor`
  read from a `model.json`, so a file-based (model-first) model can be parsed/cast in pure Java
  without hand-written definition classes. The wjj edit layer already works descriptor-only.
- [ ] **Descriptor → POJO codegen (jc, into `src-gen/`):** OWN types → Java classes; types with
  non-empty `permittedValues` → Java enum (or String field if no enum is wanted); fields from
  `fields`/`constructorParams` with getters/setters so reflect-validation passes; EXTERNAL types →
  imports of the source model's generated package. The meta-model of the generator templates
  themselves (GeneratorSet → rule(scope, kind) → ordered generators → Emit/ForEach/If/Ref tree) is
  specified in `generator-as-model.md`.
- [ ] **`mode` flag in the bundle descriptor** (wjj): `"mode": "model-first" | "code-first"`;
  wjj uses it to make model.json read-only in code-first bundles and to pick the master generator.
- [x] **Generation levels** (jc `generation-levels.md`, package-tree.md C5 — implemented on
  `feature/repo-split-four-levels`): `strategies` map + `generators` repo→key map on model/descriptor,
  four-repo persisted shape (C5; `rootRepo` removed), `mode=OVERWRITE|MERGE` derived from the level
  repo (`modeOfRepoKey`, tagged as `GenArtifact.mode`), phase-1 sidecar `.gen/<file>.base` +
  lite-parser 3-way merge for M1a (`gen.engine.MergeEngine` + `javaparser.lite.merge`), wjj marker
  rendering (`GenMergeMarkers`) and Java diff view (`LiteJavaDiff`). Phase 2 (harness agent for OPEN
  conflicts) still open.
- [x] **musterrk sandbox** (`sandbox/musterrk`, branch `feature/musterrk-model-first`) is the
  reference setup: prototype bundle = the three model descriptions (RkSeed/Tarif/Produkt, regenerated
  in the C5 four-repo format with a `generators` map), config bundles = the instance JSONs. The gen
  partition lives in `rkSeedBundle/gen/` (`pojo`/`enum`/`strategy` sets) and reaches tarif/produkt
  through their existing bundle imports; `TarifRechner` is an M1a strategy (`addStrategy`,
  `strategiesRepo`, mode MERGE with sidecar `.gen`), the six free enums land in `enumsRepo`.
  Verified end-to-end via `GenCli`: M2 WHOLESALE POJOs, M1a MERGE (first run additive-only against
  the hand-written `TarifRechner.java`, then idempotent OK against the sidecar), all generated
  sources compile. Switched to a fully **model-first** project on the same branch: `*_model.json` no
  longer `protected` (editable in wjj), hand-written M2 POJOs and the code-first `def/` machinery
  removed, `src/main/java` carries only M1a (TarifRechner strategy + six enums); the pom runs
  `jsoncasted-maven-plugin:generate` per bundle in `generate-sources` (per-bundle M2 roots below
  `target/generated-sources/jsoncasted` + build-helper `add-source`, sidecar `.gen` inside the
  bundle) — `mvn clean compile` regenerates and compiles everything.

## 5. Non-goals

- No codegen is needed **for editing** — the editor is descriptor-driven (`model-editor.md` §3.1).
  Generation exists only as an optional, one-way artifact step for kernel developers who want
  compile-time Java classes from a modeled structure.
- M2 output (`src-gen` from classes/interfaces) is wholesale regenerated — hand edits belong in the
  model.json. **Exception:** M1a files (strategies/enums — leaves of `strategiesRepo`/`enumsRepo`) are
  user-edited and merged, not overwritten — structured 3-way merge with sidecar base, no
  `@generated` control markers, abort policy per file; see jc `docs/concepts/generation-levels.md` §4.
