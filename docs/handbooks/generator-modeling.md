# Generator Modeling Handbook — how to author a generator as a JSON tree (wjj/jc)

This is the **hands-on handbook** for the generator meta-model. The *why* and the formal
specification live in the concept `docs/concepts/generator-as-model.md` (referred to as
"concept §n" below); this handbook shows *how to write a generator document* — structure,
calculators, examples, best practices. Everything here is implemented in jc
(`de.jare.jsoncasted.gen`, `de.jare.jsoncasted.gen.engine`) and editable in the wjj model
editor like any other model instance.

All documents in this repository are in English (the projects are public on GitHub and serve
the international audience).

## 1. The 60-second version

A generator is one JSON document (root type `GeneratorSet`), stored in the **gen partition of
a bundle** (the `gen/` folder next to the bundle's `.woodbundle.json`). The model binds
generator documents to its level repos via the `generators` map (`{ target, key }` entries,
jc `docs/concepts/generation-levels.md` §2) — the **key is the `GeneratorSet.name`**, not a
file name. A minimal working generator:

```json
{
  "name": "pojo",
  "settings": { "targetRoot": "src-gen/" },
  "rules": [
    {
      "kind": "CLASS",
      "scope": { "scopes": ["TYPE"] },
      "generators": [
        {
          "name": "class-body",
          "body": {
            "_class": "IfNode",
            "condition": { "_class": "ExprCondition", "expr": "exists(type.fields)" },
            "thenBody": [
              { "_class": "EmitNode", "text": ["public class ${simpleName} {"] },
              {
                "_class": "ForEachNode",
                "path": "fields",
                "body": [
                  { "_class": "EmitNode", "text": ["  private ${field.typeName} ${field.fieldName};"] }
                ]
              },
              { "_class": "EmitNode", "text": ["}"] }
            ]
          }
        }
      ]
    }
  ]
}
```

Run it with the jc facade (`GenService.runGen` / `GenCli`), via Maven with the
`jsonCasted-maven-plugin` (`generate` goal, jc `docs/concepts/maven-plugin.md`), or from the wjj
UI (Bundle menu → "Generate from Active Bundle...", or the bundle popup in the project sidebar).
The engine emits one file per own modeled type into the M2 target root
(`target/generated-sources/jsoncasted`), with a generated header, `package …;` and an
**auto-collected import block**; M1a repos are merged into `src/main/java`.

**Which generator runs on which model** is declared by the bundle, not by the caller: the bundle
main's `_woodModel` points at the descriptor, and the descriptor's `generators` map binds each
level repo to a `GeneratorSet.name` key resolved in the bundle's `gen/` partition (§10). To run
*ad hoc variants* — another model file, only some keys, a rebound repo — use the per-run
parameterization: `GenOptions.modelFileName` / `generatorKeyOverrides` / `onlyKeys`
(`GenService.runGen`), persisted repeatable profiles in `.woodbundle.json` → `genRuns[]`
(`GenRunProfile`, applied via `GenService.runGenProfile` / `withProfile`), the wjj run dialog
(profile dropdown + key checkboxes + model combo), or the plugin flags
`-Djsoncasted.profile` / `-Djsoncasted.generators` / `-Djsoncasted.model`.

## 2. Document structure reference

```
GeneratorSet                       root document; name = resolution key in the bundle gen partition
 ├─ imports   : string[]            bundle imports (with optional key, concept §4)
 ├─ settings  : GeneratorSettings  targetRoot, encoding, overwrite, header, autoImports, llm, agentMerge
 └─ rules[]   : GeneratorRule
     ├─ kind           : string    CLASS | INTERFACE | IMPL | DELEGATE | BUILDER | TEST | SCHEMA | DOC | custom
     ├─ scope          : ScopeSelector
     ├─ fileNamePattern: string    default "{packagePath}/{simpleName}{kindSuffix}.java"
     ├─ sets[]         : SetDefNode    custom sets (evaluated before params/generators)
     ├─ params[]       : ParamDefNode  userParam* strings (evaluated after sets)
     └─ generators[]   : Generator     1..n, explicit order; contributions concatenate in order
         ├─ name     : string
         ├─ guard    : Condition?     fine-grained filter inside one (element, kind)
         ├─ fileName : string?        own file, or "param:<name>" = internal document (no file)
         ├─ allowLlm : Boolean?       permit the LLM calculator in this generator
         └─ body     : TemplateNode   Emit | ForEach | If | Ref
```

Template nodes:

| Node | Fields | Meaning |
|---|---|---|
| `Emit` | `text: string[]` | literal lines, joined with `"\n"` (code stays line-readable in JSON) |
| `ForEach` | `path: string`, `body: TemplateNode[]` | loop over a set/collection path; binds the loop variable |
| `If` | `condition: Condition`, `thenBody: TemplateNode[]`, `elseBody: TemplateNode[]` | conditional subtree; `elseBody` optional |
| `Ref` | `link: string` | pull a fragment by `_woodLink` (`"baseBundle::42"`, `"self::7"`) into this position |

In raw JSON, every interface-typed field (`body`, `thenBody`/`elseBody`/`body` elements,
`condition`, `operands`/`operand`) carries a `_class` tag naming the implementor — in wjj you
pick the node type in the editor and the tag is written for you (see §6.1 for an example).

Conditions (the `Condition` polymorphic type):

| Condition | Fields | Meaning |
|---|---|---|
| `And` / `Or` | `operands: Condition[]` | boolean combinators |
| `Not` | `operand: Condition` | negation |
| `Predicate` | `path`, `calc`, `value` | leaf: registered bool calculator applied to a context path |
| `Expr` | `expr: string` | expression sugar, compiled by the `EXPR` calculator into exactly this tree |

## 3. Context variables

Bound by the engine while interpreting (concept §5). Paths are dot-navigated in `${...}`:

| Variable | Type | Bound at |
|---|---|---|
| `model`, `modelName` | descriptor / string | always |
| `types` | `TypedSet<JsonTypeDescriptor>` | rule scope (`ForEach path="types"` iterates it; loop var `type`) |
| `kind` | rule kind string | per rule |
| `repo` | enclosing repo node | `REPO` scope frame |
| `type`, `fqn`, `simpleName` | current type / FQN / simple name | `TYPE` scope |
| `packagePath` | list of package segments | per type/package |
| `packageDecl` | `"de.jare.demo"`-style string | per type/package |
| `llm`, `llmModel`, `llmProvider` | LLM config / model / provider | when `settings.llm` is set |
| loop variable (e.g. `field`) + `<var>Type` | element + its declared element type | inside `ForEach` |
| set names (`fields`, `customSet42`, …) and `userParam*` names | typed sets / strings | rule level, after `sets[]` / `params[]` evaluation |

Inside `ForEach path="fields"` the loop variable is `field`; `constructorParams` →
`constructorParam`, `enumLiterals` → `enumLiteral`, `supertypes` → `supertype`, and any custom
set by its name. `ForEach` resolves custom set names first, then collection paths.

## 4. Placeholders and interpolation

Every `Emit` line, `fileName`/`fileNamePattern` and `ParamDefNode` value is a **template
string**: literal text plus `${...}` placeholders.

- `${path}` — context navigation: `${simpleName}`, `${field.typeName}`, `${packageDecl}`.
- `${Calc(arg)}` — calculator call. The argument is itself a template expression, evaluated
  recursively, **innermost first**: `${UpperKebab(Snake(field.fieldName))}` works (outer
  parens match greedily, the inner call stays intact).
- Quoted literals are accepted directly: `${now('yyyy-MM-dd')}`.
- Unknown calculator name, signature mismatch, invalid pattern → `GenException` (fail loud).

Example: `"get${UpperKebab(field.fieldName)}()"` with `field.fieldName = "maxSum"` →
`getMaxSum()`.

**Internal documents:** a generator with `fileName = "param:userParam88"` writes no file; its
output is appended to the context variable `userParam88`, consumable by later generators or
by the LLM calculator as prompt material (e.g. a generated table of contents).

## 5. Calculator catalog

Calculators are code-side registered objects referenced by **name only** (whitebox rule:
templates never name classes). Each calculator declares its *purpose* as its
`CalculatorSignature`; registration can never mismatch signature and implementation, and the
engine checks op↔signature at evaluation. Names are case-insensitive.

### 5.1 Signature overview

| Signature | Direction | Used by |
|---|---|---|
| `STRING_TO_STRING` | scalar string transform | `${Name(arg)}` in template strings |
| `STR_STR_TO_STR` | two strings in, string out | `${LLM(systemPrompt, userPrompt)}` |
| `SET_TO_SET` | opaque set transform | `SetDefNode op=CALC` |
| `SQL_SET_TO_SET` | set transform via SQL-WHERE query | `SetDefNode op=SQL` |
| `STR_TO_BOOL` | one path in, boolean out | conditions (`EXISTS`, `NONEMPTY`) |
| `STR_STR_TO_BOOL` | two strings, boolean out | conditions (lexicographic compare) |
| `STR_NUM_TO_BOOL` | two operands as numbers, boolean out | conditions (numeric compare) |
| `STRING_TO_BOOL` | expression string in, boolean out | `ExprCondition` (`EXPR`) |

### 5.2 String calculators (`STRING_TO_STRING`) — built-in

Word-splitting calculators split the input on camelCase/kebab/snake boundaries first:

| Name | Example (`maxSumInsured`) | Result |
|---|---|---|
| `UpperKebab` | `UpperKebab(maxSumInsured)` | `MaxSumInsured` |
| `LowerKebab` | `LowerKebab(maxSumInsured)` | `max-sum-insured` |
| `Snake` | `Snake(maxSumInsured)` | `max_sum_insured` |
| `UpperSnake` | `UpperSnake(maxSumInsured)` | `MAX_SUM_INSURED` |
| `Camel` | `Camel(max_sum_insured)` | `maxSumInsured` |
| `Upper` | `Upper(maxSumInsured)` | `MAXSUMINSURED` |
| `Lower` | `Lower(MaxSumInsured)` | `maxsuminsured` |
| `Capitalize` | `Capitalize(max_sum)` | `Maxsum` |

Raw-string calculators (no word splitting — dots survive, for package/class names):

| Name | Example | Result |
|---|---|---|
| `SimpleName` | `SimpleName(de.jare.demo.A)` | `A` |
| `VarName` | `VarName(de.jare.demo.A)` | `a` (simple name, first char lowercased) |

Date/time calculators — the input string is a `DateTimeFormatter` pattern, optionally
`<pattern>|<zoneId>`:

| Name | Example | Result |
|---|---|---|
| `now` | `${now('yyyy-MM-dd HH:mm\|Europe/Berlin')}` | current date-time in that zone |
| `today` | `${today('yyyy-MM-dd')}` | current date, system default zone |

Invalid pattern or zone → `GenException`.

### 5.3 Boolean calculators (conditions)

`STR_TO_BOOL`: `EXISTS` (path resolves non-null), `NONEMPTY` (non-null and non-empty
string/collection/map/array).

`STR_STR_TO_BOOL` (lexicographic): `EQ`, `NE`, `LT`, `LE`, `GT`, `GE`, `MATCHES` (regex),
`CONTAINS`.

`STR_NUM_TO_BOOL` (numeric): `EQ_NUM`, `NE_NUM`, `LT_NUM`, `LE_NUM`, `GT_NUM`, `GE_NUM`.

`STRING_TO_BOOL`: `EXPR` — the expression sugar (see §6.2).

Usage in a `Predicate` condition: `{ "path": "field.required", "calc": "EQ", "value": "true" }`.
Two-operand predicates fail loudly on unresolved paths; `EXISTS`/`NONEMPTY` are null-tolerant
(unknown path → false).

### 5.4 Set calculators

| Name | Signature | Meaning |
|---|---|---|
| `SQL` | `SQL_SET_TO_SET` | `SetDefNode op=SQL`, `query = "WHERE path op literal [AND …]"`, ops `= != < <= > >= matches contains` |

Custom `SET_TO_SET` calculators can be registered in code (`CalculatorRegistry.registerSetCalculator`);
the template then references them by name with `op=CALC`.

### 5.5 The LLM calculator (`STR_STR_TO_STR`)

`${LLM(systemPrompt, userPrompt)}` — first string is the system prompt, second the user
prompt (which may contain `${...}` placeholders, e.g. an internal `param:` document). Requires
`settings.llm` (`provider`, `endpoint`, `model`, optional `temperature`, `maxTokens`,
`apiKeyEnv` = **name of the env var** holding the key) and `allowLlm: true` on the using
generator. Non-deterministic — see best practices §11.

## 6. Conditions and guards

### 6.1 Hand-written trees

```json
{ "_class": "AndCondition", "operands": [
    { "_class": "PredicateCondition", "path": "type.visibility", "calc": "EQ", "value": "PUBLIC" },
    { "_class": "NotCondition", "operand":
        { "_class": "PredicateCondition", "path": "type.fields", "calc": "NONEMPTY" } }
] }
```

Interface-typed fields (`TemplateNode`, `Condition`) carry a `_class` tag naming the
implementor (`EmitNode`, `ForEachNode`, `IfNode`, `RefNode` / `AndCondition`, `OrCondition`,
`NotCondition`, `PredicateCondition`, `ExprCondition`); in wjj you pick the node type in the
editor and the tag is written for you.

Guards exist at two levels (concept §5): **rule-level** scope filtering is done via the
`ScopeSelector` (§7); a rule-level `guard` filters the iterated elements coarsely, a
**generator-level** `guard` filters within one (element, kind) — e.g. per field.

### 6.2 Expression sugar (`Expr`)

`{ "expr": "type.visibility == PUBLIC && exists(type.fields)" }` — compiled by `ExprParser`
(recursive descent) into the canonical tree above. Grammar:

```
expr    := orExpr
orExpr  := andExpr ( ("or" | "||") andExpr )*
andExpr := notExpr ( ("and" | "&&") notExpr )*
notExpr := ("not" | "!") notExpr | primary
primary := "(" expr ")" | "exists" "(" path ")" | path op literal
op      := == != < <= > >= matches contains     (bare numeric literal → *_NUM variant;
                                                  quoted string → lexicographic)
```

`path != null` → `EXISTS`, `path == null` → `not EXISTS`. Hand-written trees and expr sugar
share one evaluation semantics (`PredicateEval`, null-tolerant for `EXISTS`, loud for
two-operand predicates on unresolved paths).

Edit-time check: `GenSetValidator.validate(set)` reports unknown bool calculators,
wrong-signature predicates and unparseable exprs **without running the engine** — wjj shows
the findings as markers on the generator nodes.

## 7. Scope selectors and the outer loop

`ScopeSelector` decides what the rule iterates (concept §2):

- `scopes: ["TYPE"]` (default) — once per own modeled type. `["MODEL"]` — once per generator
  set (index/aggregator files). `["PACKAGE"]` — once per repo node of the four repo trees,
  deduplicated by package path (`package-info.java`, root `module-info.java`).
  `["REPO", "TYPE"]` — inserts the repo loop as an intermediate frame (binds `repo`), the
  type loop then yields only the types hosted directly in that repo; the **mode (OVERWRITE
  vs MERGE) is derived from the repo** (`classesRepo`/`interfacesRepo` → M2,
  `enumsRepo`/`strategiesRepo` → M1a). `MODEL`/`TYPE` must be last in the path.
- Filters (combinable, applied per type): `visibility = PUBLIC`, `enumOnly = true`,
  `namePattern` (regex on `simpleName`), `packagePattern` (e.g. `de.jare.musterrk.**`),
  `rootOnly = true`.
- Never iterated: primitives/basic types and EXTERNAL/DEEP_EXTERNAL (foreign) types — they
  are reference-only (concept §7 classification table).

Packages come from the **descriptor repo trees**, not from parsing `typeName` strings
(concept §7, jc `package-tree.md` variant C5): `classesRepo`/`interfacesRepo`/`enumsRepo`/
`strategiesRepo`, nested `subRepos`, leaves store the simple name, FQN = repo path + name.

## 8. Custom sets (`sets[]`)

`SetDefNode` defines a derived, typed set (`Set<T>` — `elementType` is mandatory) from a
`source` path (e.g. `fields`), evaluated before params and generators:

```json
{
  "name": "customSet42",
  "elementType": "de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor",
  "source": "fields",
  "op": "SQL",
  "query": "WHERE required = true AND typeName contains jare"
}
```

- `op = SQL` — `query` = `WHERE <term> [AND <term> …]`, terms `path op literal`, ops
  `= != < <= > >= matches contains` (mapped onto condition evaluation).
- `op = CALC` — `query` = name of a registered `SET_TO_SET` set calculator; in-type is checked
  against the source set's element type.
- `op = DEPSORT` — dependency sort instead of filter. Fields:
  - `searchGetter` — path evaluated on each element to get its key (default: the element
    itself). Dot-paths allowed, no lists; `[0]`, `[1]`, `[-1]` (last) index segments are
    resolved. Unresolvable path → `GenException` (strict, no silent fallback); duplicate keys
    → `GenException`.
  - `dependencies` — array of dot-paths from an element to the keys it depends on, e.g.
    `["fields.typeName", "constructorParams.typeName"]` (additive: all are iterated). Resolved
    values naming elements **outside the set are dropped** — no external hits are possible.
  - `sortMode` — `ASC` (independent elements first, depth ascending) / `DESC`.
  - `traversal` — `PRE` (preorder) / `POST` (postorder). **Uniqueness:** an element already in
    the result set is never added twice. Worked example: if A, B, C are already in the result
    and POST traversal of `G → H → {B, C, D}` arrives, the output order is `…, D, H, G` — B and
    C are not re-added.
  - `onCycle` — `ERROR` (default) or `IGNORE` (cycle cut with a collected warning).

`ForEach path="customSet42"` then iterates the result; the loop variable gets the declared
`elementType` and items are checked against it at generation time (descriptor-driven type
safety).

## 9. User params (`params[]`)

`ParamDefNode { name, value }` — e.g. `userParam101 = "impl-${Snake(simpleName)}-v1"`. The value
is a template string evaluated **exactly like an Emit line** (literals + nested `${...}`
calculator calls). Params are evaluated in list order after the sets; each result is bound
under its name, so later params and templates reference `${userParam101}`. The name must be a
plain identifier (no dots — dots are context navigation), otherwise `GenException`.

## 10. Files, kinds and output modes

- `kind` is an open switch: well-known kinds `CLASS | INTERFACE | IMPL | DELEGATE | BUILDER |
  TEST | SCHEMA | DOC` with default file suffixes (`""`, `Interface`, `Impl`, `Delegate`,
  `Builder`, `Test`, `.schema`, `.md`); a custom kind string works together with an explicit
  `fileNamePattern` (e.g. `XTest.java`) — no meta-model change needed (concept §3).
- Default document: `{targetRoot}/{packagePath}/{simpleName}{kindSuffix}.java`, assembled as
  header + `package …;` + import block (side channel) + concatenated generator contributions.
- `fileName` on a generator opens an additional own document; `fileName = "param:<name>"`
  writes an internal document instead (§4).
- **Mode** is bound by the model's `generators` map, not chosen in the template (concept §6):
  - `OVERWRITE` (M2 — `classes`/`interfacesRepo`): `targetRoot` is overwritten wholesale;
    deterministic, idempotent; user code never lives here.
  - `MERGE` (M1a — `strategies`/`enumsRepo`): per file a structured three-way merge (lite
    Java parser AST, member matching by signature; base = sidecar `.gen/<file>.base`, ours =
    new emission, theirs = user-edited file). Added by gen → inserted; removed by gen and
    untouched → removed; signature changed + user body unchanged → gen wins; both bodies
    changed → conflict: default keep-user + report entry, or `OPEN` when
    `settings.agentMerge = true` (phase-2 harness agent, concept §6.4). Members overlapping
    an `ErrorNode` (crash region) are pinned to theirs verbatim. Writes are atomic; the
    generator **never leaves non-compilable code behind** (unparseable result → abort file,
    keep old, ERROR in the run report). Per-file abort policy, never a global hard stop.

## 11. Best practices

1. **One file, one owner.** Never let one generator key serve both an M2 and an M1a level
   (hard-validated bundle-wide). M2 = OVERWRITE structure, M1a = MERGE user-edited files.
2. **Keep M2 deterministic.** No LLM calculator in code artifacts; use it only for DOC/SCHEMA
   artifacts (`.md` per package/class, reports) where non-determinism is acceptable. Put the
   license/AI label into `settings.header` — never hand-written into Emit lines.
3. **Don't hand-write imports.** The engine collects referenced `JsonType`s into the import
   block automatically (`autoImports: true`); hand-written import lines are redundant.
4. **Emit as lines.** Keep `Emit.text` a list of lines — the generated code stays readable and
   diffable inside the JSON itself.
5. **Coarse vs fine guards.** Put type-level filters in the `scope` selector; per-element
   conditions (e.g. `field.required`) as generator-level `guard` or `If` nodes. Prefer `Expr`
   sugar for readability; hand-written trees when you need `Not`/nesting explicitly.
6. **Order matters where it matters.** Use `DEPSORT` sets when generated code references other
   generated members and declaration order is significant; otherwise plain `ForEach` order is
   fine (all files of a package compile together).
7. **Name keys, not files.** Reference generator sets by `GeneratorSet.name` in the model's
   `generators` map and in `imports`; file names are an implementation detail.
8. **Split reusable fragments** into a base bundle's gen partition and pull them with
   `Ref link="baseBundle::42"`; the own bundle overrides by generator name. Use the import
   `key` to namespace `key::id` fragments.
9. **Params for prompt material.** Build internal documents via `fileName = "param:…"` and feed
   them to `${LLM(…)}` — e.g. a per-package `DOC` generator that summarizes the package's
   types.
10. **Validate early.** Run `GenSetValidator` (wjj shows markers automatically): unknown
    calculators, wrong signatures and unparseable exprs are caught before any code is written.
11. **Register custom calculators in code, reference by name.** The whitebox rule holds:
    templates contain names only; the signature on the calculator class guarantees the wiring.
12. **Read the run report.** Per-file status (`OK`, `OK_AGENT` with `gen.merge.agent` marker,
    `ERROR`/`SKIPPED` with conflict lists) — conflicts are reported, never silently dropped.

## 12. Complete examples

### 12.1 POJO class generator (M2, OVERWRITE) with getters

```json
{
  "name": "pojo",
  "settings": {
    "targetRoot": "src-gen/",
    "header": ["// Generated by jc GeneratorEngine - do not edit",
               "// License: EPL-2.0 (c) Example AG"]
  },
  "rules": [
    {
      "kind": "CLASS",
      "scope": { "scopes": ["TYPE"] },
      "sets": [
        {
          "name": "requiredFields",
          "elementType": "de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor",
          "source": "fields",
          "op": "SQL",
          "query": "WHERE required = true"
        }
      ],
      "params": [
        { "name": "userParamImplTag", "value": "impl-${Snake(simpleName)}-v1" }
      ],
      "generators": [
        {
          "name": "fields-and-accessors",
          "body": {
            "_class": "IfNode",
            "condition": { "_class": "ExprCondition", "expr": "exists(type.fields)" },
            "thenBody": [
              { "_class": "EmitNode", "text": ["public class ${simpleName} {", "  // ${userParamImplTag}"] },
              { "_class": "ForEachNode", "path": "fields", "body": [
                  { "_class": "EmitNode", "text": ["  private ${field.typeName} ${field.fieldName};"] }
              ]},
              { "_class": "ForEachNode", "path": "fields", "body": [
                  { "_class": "EmitNode", "text": [
                    "  public ${field.typeName} get${UpperKebab(field.fieldName)}() {",
                    "    return ${field.fieldName};",
                    "  }",
                    "  public void set${UpperKebab(field.fieldName)}(${field.typeName} ${field.fieldName}) {",
                    "    this.${field.fieldName} = ${field.fieldName};",
                    "  }"
                  ]}
              ]},
              { "_class": "EmitNode", "text": ["}"] }
            ]
          }
        }
      ]
    }
  ]
}
```

### 12.2 Enum generator (M1a, MERGE — user edits the emitted file)

```json
{
  "name": "enumM1a",
  "settings": { "targetRoot": "src/", "agentMerge": true },
  "rules": [
    {
      "kind": "CLASS",
      "scope": { "scopes": ["REPO", "TYPE"], "enumOnly": true },
      "generators": [
        {
          "name": "enum-body",
          "body": {
            "_class": "IfNode",
            "thenBody": [
              { "_class": "EmitNode", "text": ["public enum ${simpleName} {"] },
              { "_class": "ForEachNode", "path": "enumLiterals", "body": [
                  { "_class": "EmitNode", "text": ["  ${enumLiteral},"] }
              ]},
              { "_class": "EmitNode", "text": [";"] },
              { "_class": "ForEachNode", "path": "requiredFields", "body": [
                  { "_class": "EmitNode", "text": ["  // strategy hook for ${field.fieldName} — user may implement"] }
              ]},
              { "_class": "EmitNode", "text": ["}"] }
            ]
          }
        }
      ]
    }
  ]
}
```

The `strategiesRepo`/`enumsRepo` repos make this rule run with `mode = MERGE`: the first run
creates the file, later runs merge structurally against the sidecar base; user-added methods
survive, conflicts are reported (or resolved by the harness agent when `agentMerge: true`).

### 12.3 Per-package DOC generator (LLM, non-code)

```json
{
  "name": "pkgdoc",
  "settings": {
    "targetRoot": "docs-gen/",
    "llm": { "provider": "ollama", "endpoint": "http://localhost:11434",
             "model": "llama2:13b", "temperature": 0.2 }
  },
  "rules": [
    {
      "kind": "DOC",
      "scope": { "scopes": ["PACKAGE"] },
      "fileNamePattern": "{packagePath}/package.md",
      "generators": [
        {
          "name": "collect",
          "fileName": "param:userParam88",
          "allowLlm": true,
          "body": { "_class": "IfNode", "thenBody": [
            { "_class": "ForEachNode", "path": "types", "body": [
                { "_class": "EmitNode", "text": ["- ${type.typeName}"] }
            ]}
          ]}
        },
        {
          "name": "doc",
          "allowLlm": true,
          "body": { "_class": "IfNode", "thenBody": [
            { "_class": "EmitNode", "text": ["# Package ${packageDecl}", "",
                       "${LLM('You document a Java package. Be concise.', userParam88)}"] }
          ]}
        }
      ]
    }
  ]
}
```

## 13. Errors and failure semantics

- Template-time problems (unknown calculator, signature mismatch, bad date pattern, bad expr,
  non-identifier param name, unresolvable strict dep path) → `GenException` with a precise
  message; the affected artifact is not written.
- Merge-time problems are **per file, never a global hard stop** (concept §6.3): unparseable
  target → skip + ERROR in the `GenRunReport`; no sidecar → additive-only fallback; unparseable
  merge result → abort file, keep old content. wjj shows the findings as markers on the
  generator nodes.
- `GenSetValidator` catches template errors at edit time, before any run.

## 14. Executable reference

The test suites are the executable specification of every feature above (jc):
`GeneratorEngineNGTest`, `CalculatorNGTest`, `DepSortNGTest`, `GenFacadeNGTest`,
`GenServiceNGTest`, `GeneratorBundleImportNGTest`, `GeneratorKeyWiringNGTest`,
`GeneratorSetDefinitionNGTest`, `ModelRoundtripLoopNGTest`, `MergeEngineNGTest`,
`MergeAgentNGTest` — plus harnes `MergeLoopNGTest` for the phase-2 merge loop.

Related: concept `docs/concepts/generator-as-model.md` (formal spec),
`docs/concepts/artifact-generation.md` (pipeline position), jc `docs/concepts/generation-levels.md`
(modes/levels), jc `docs/concepts/package-tree.md` (repo trees), jc `docs/concepts/maven-plugin.md`
(running via Maven), harnes `docs/concepts/harness.md` (merge loop / LLM floor).
