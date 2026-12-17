# Generator as Model — generator templates as a typed JSON tree (wjj/jc)

## Purpose and scope

This concept defines the **meta-model for generator templates**: a generator is not a text file
(Velocity/FreeMarker/JET) but a **typed, linkable JSON tree** described by its own `JsonModel`,
edited in wjj with the same machinery as any other model instance (validation, undo/redo, diff,
`_woodLink` cross-references). A jc-side engine interprets the tree and emits artifacts.

It complements `artifact-generation.md` (model-first as optional pre-layer, then code-first):
this document specifies *what a generator document looks like*, `artifact-generation.md`
specifies *where it sits in the project pipeline* (prototype bundle → `src-gen/`).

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
 │                  overwrite: "wholesale" }   ← no user-code-blocks (artifact-generation.md §5)
 └─ rules[]      : GeneratorRule
     ├─ scope    : ScopeSelector   ← which model elements this rule iterates (default: all OWN types)
     ├─ kind     : TemplateKind    ← the "switch": CLASS | INTERFACE | IMPL | DELEGATE | BUILDER | TEST | SCHEMA | DOC | custom
     │                               default file name per kind: {packagePath}/{simpleName}{kindSuffix}.java (§7)
     └─ generators[] : Generator    ← 1..n, explicit order; file = concatenation of contributions in order
          ├─ guard : Condition?    ← e.g. only PUBLIC types, only fields annotated @deprecated
          ├─ fileName? : String    ← optional override: emit a separate file instead of a section
          └─ body : TemplateNode  ← template tree: Emit | ForEach | If | Ref
```

Two loop levels:

1. **Outer loop** — over the modeled types. The engine iterates the **own modeled types**, which
   come from the persisted `rootRepo` tree of the descriptor (flattened into `describedTypes` on
   load — see §7 and jc `docs/concepts/package-tree.md`); in the code-first case the
   Descriptor→`JsonModel` converter (`artifact-generation.md` §4) unifies the two directions.
   Non-modeled entries of the map (basic/foreign) and EXTERNAL clones are reference-only and are
   never iterated.
2. **Inner loops** — inside a generator body, `ForEach` over `fields` / `constructorParams` /
   `enumLiterals` / `supertypes` of the current type (the Acceleo `[for]` equivalent as a tree node).

## 2. Scope selector (what the outer loop iterates)

Default scope: **all own modeled types** (the types hosted in the `rootRepo` tree, §7) —
EXTERNAL/DEEP_EXTERNAL clones and non-modeled (basic/foreign) map entries are never regenerated
(rule 4 of `artifact-generation.md`, consistent with the construct guards).

Refinements (combinable filters):

- `visibility = PUBLIC` — only exported types
- `isEnum` — types with non-empty `permittedValues`
- `namePattern` — regex/glob on `simpleName`
- `packagePattern` — only types under matching repo paths (e.g. `de.jare.musterrk.**`)
- `rootOnly` — only the descriptor root type
- `scope = MODEL` — run once per generator set, not per type (aggregator/index files)
- `scope = PACKAGE` — run once per repo node of the `rootRepo` tree (for `package-info.java`
  per package, `module-info.java` at the root)

## 3. Template kind (the switch) and files

`kind` selects the artifact family for one model element. It is an **open switch**: well-known
kinds (`CLASS`, `INTERFACE`, `IMPL`, `DELEGATE`, `BUILDER`, `TEST`, `SCHEMA`, `DOC`) come with a
default `fileName` convention (`{typeName}.java`, `{typeName}Interface.java`, …), but a rule may
use a custom kind string together with an explicit `fileNamePattern` — e.g. `XTest.java` requires
no meta-model change.

Per (type, kind) there are **one or more generators** (ordered). The generated file is the
concatenation of all generator contributions in order (e.g. one generator for fields, one for
methods, both into `X.java`). A generator with a `fileName` override emits its own file instead.

## 4. Multi-file generators and linking

Generators and reusable fragments may be distributed over several JSON documents. Cross-document
references use the existing wood-link mechanism (`"_woodLink": "generatorBundle::42"`), so a
fragment can live in an imported generator bundle. A project-level generator document may
**override** a bundle generator with the same (kind, name) — the EMF genmodel customization
idea, but as data.

Template node `Ref` pulls a fragment by `_woodLink` into the current position.

## 5. Guards and context

- Rule-level guard filters the iterated elements (coarse).
- Generator-level guard filters within one (type, kind) (fine, e.g. per field).
- Context variables bound during interpretation: `model`, `bundle`, `type`, `kind`, `packagePath`
  (list of repo segments), `simpleName`, `fqn`, plus the inner-loop variable (`field`, …).
- **Imports are a side channel, not hand-written**: because the engine knows the model, referenced
  `JsonType`s are collected automatically into the import block (unlike MTL, where imports are
  emitted manually).

## 6. Output semantics

- `targetRoot` (default `src-gen/`) is **overwritten wholesale** on regeneration — deterministic
  order, idempotent, no merge, no user-code-blocks (non-goal, `artifact-generation.md` §5).
- In a wjj project the output lands in the existing **`gen` partition** (`project-view.md`:
  output of a generator, default `readonly`) — the concept plugs into the project layer seamlessly.
- Generated files carry a generated-header marker.

## 7. Packages — input from the jc repo tree

Package information is **not** parsed out of `typeName` strings — it comes from the persisted repo
tree of the descriptor, decided in jc `docs/concepts/package-tree.md` (variant C4):

- The descriptor file carries a single `rootRepo` node (`JsonRepo`-typed): `repoName` is one
  package segment, the root may be `""` (default package), `subRepos` nest deeper segments,
  `contents` hosts the `JsonTypeDescriptor` leaves. Leaves store the **simple name**; the in-memory
  `typeName` is the FQN = `repoPath + "." + simpleName`.
- Read transform (jc): flatten `rootRepo` → `describedTypes` map with FQN keys. Write transform
  (`describe()`): group classes by FQN package prefix into the nested tree. The generator consumes
  only the flattened in-memory view.
- Per iterated type the generator resolves: `packagePath` (list of segments), `simpleName`,
  `fqn`. Output file = `{targetRoot}/{packagePath as directories}/{simpleName}{kindSuffix}.java`;
  the file header carries `package a.b.c;`.
- `scope = PACKAGE` iterates the repo nodes themselves → `package-info.java` per package,
  `module-info.java` at the root.
- **Classification** (who is iterated/generated at all):

  | Category | Recognition | Generated? |
  |---|---|---|
  | basic / primitive (`String`, `int`, `Double`…) | name in `JsonModel.addBasicModel()` set, `primitive` flag | never — referenced only |
  | foreign (Swing, AWT, java.lang classes) | `origin` EXTERNAL/DEEP_EXTERNAL — imported from a separate model | never — referenced only |
  | own modeled types (in the `rootRepo` tree) | `origin` OWN, placed in the tree | yes |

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
| Merge behavior | user-code protected regions | user code blocks | none — wholesale regeneration |
| Validation/typing of templates | XMI schema | MTL metamodel | `JsonModel` of the generator itself: validation, links, undo, diff, git-friendly |

EMF's genmodel already embodies the same shape: a decorator model that decides per class *which*
artifacts are generated and *how* (GenClass flags) — we replace XMI/XML with JSON and make the
"which/how" editable in the same wjj editor as everything else.

## 9. Open items

- [ ] Generator meta-model as jc definitions (bootstrap like `WoodProjectDefinition`), so
      generator JSONs are validated/edited in wjj.
- [ ] Interpreter engine in jc: walks `GeneratorSet` → rules → generators → template tree.
- [ ] Descriptor→`JsonModel` converter (`artifact-generation.md` §4) so the outer loop works
      identically in model-first and code-first.
- [ ] Import collection side channel.
- [ ] Override resolution for linked generator documents (project overrides bundle).
- [ ] Package resolution is specified in §7 (input: jc `docs/concepts/package-tree.md`, variant C4);
      still open there: field name (`rootRepo`), `_class`-in-`contents` spike, `basePackage`
      placement, legacy-file migration, wjj model-editor retarget to the tree.
