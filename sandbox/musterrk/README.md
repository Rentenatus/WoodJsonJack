# musterrk — Mock pattern for modular modeling with jc + wjj

Demonstration on a workbench (wjj project `sandbox/musterrk`, one project with three bundles):

- **RkSeed** (`json/rkSeedBundle`) — model `RkSeed`, almost only PUBLIC types (everything exportable/referenceable). Contains the **freely modeled enums** `TarifArt`, `ProduktArt`, `GewinnVerband` (`FreierEnumWert`/`FreierEnumBuilder`, no Java enum class) — as `permittedValues` (literal→name map) in the descriptor, PUBLIC, carried into Tarif/Produkt as EXTERNAL clones.
- **Tarif** (`json/tarifBundle`) — model `Tarif`, imports the publics of RkSeed (`importPublics`, default `SURFACE_ONLY`) → RkSeed types are **EXTERNAL** clones in Tarif. Own root `Tarif` is PUBLIC, `TarifBaustein` stays PROTECTED.
- **Produkt** (`json/produktBundle`) — model `Produkt`, imports RkSeed **and** Tarif → `Tarif` EXTERNAL, RkSeed/TarifRechner EXTERNAL (direct import), `TarifBaustein` DEEP_EXTERNAL. In wjj: model view (F6) colors EXTERNAL/DEEP_EXTERNAL turquoise.

## Layout

```
sandbox/musterrk/
├── pom.xml                          ← own Maven module; jsoncasted-maven-plugin (3 executions, one per
│                                        bundle) generates in generate-sources, build-helper adds the
│                                        per-bundle M2 roots below target/generated-sources/jsoncasted
├── src/main/java/de/jare/musterrk/  ← M1a only (user-editable, MERGE with sidecar .gen):
│   ├── math/calculator/TarifRechner.java   ← strategy (strategiesRepo) — mocked mathematics, user-owned calc()
│   └── model/                       ← the six free enums as real Java enums (enumsRepo, MERGE)
├── .wood/project.json               ← wjj project "musterrk", one root ./json
└── json/
    ├── rkSeedBundle/   (.woodbundle.json, rk_seed.json, rk_seed_model.json, gen/{pojo,enum,strategy}.json, .gen/…)
    ├── tarifBundle/    (imports: json/rkSeedBundle)
    └── produktBundle/  (imports: json/rkSeedBundle, json/tarifBundle)
```

The `*_model.json` descriptors are the **source of truth** (no longer `protected` — edit them in the wjj
model editor). M2 POJOs (`RkSeed`, `Tarif`, …) are generated, never hand-written.

## Build & Generate (model-first)

```bash
cd sandbox/musterrk
mvn clean compile    # jsoncasted:generate runs per bundle in generate-sources, then compiles
#   rkSeedBundle: 10 files (3 M2 WHOLESALE + 6 enums + 1 strategy MERGE), tarif/produkt: 2 M2 each
```

- The `*_model.json` descriptors are **editable** in wjj (model editor) — they are the model now.
- `json/rkSeedBundle/gen/` holds the generator sets (`pojo`, `enum`, `strategy`); tarif/produkt reach
  them through their existing bundle imports. Each `*_model.json` binds its level repos via `generators`
  (`classes→pojo`, `enums→enum`, `strategies→strategy`); the mode comes from the repo (M2=OVERWRITE,
  M1a=MERGE).
- M2 (classes/interfaces) → per-bundle root `target/generated-sources/jsoncasted/<bundle>` (WHOLESALE
  clears its root, hence per-bundle), added as source root by build-helper. M1a (strategies/enums) →
  MERGE into `src/main/java`, sidecar base `json/<bundle>/.gen/<file>.base` (never under `target/`).
- In wjj: Bundle menu → "Generate from Active Bundle..." or the bundle popup → "Generate from bundle..."
  (same engine, `GenService`, with profile/key/model selection).
- The main JSONs reference their model via `_woodModel`; cross-bundle links use `bundleName::id`
  (e.g. `"_woodLink": "tarifBundle::1"`).

> **Direction note:** the code-first direction (hand-written POJOs + `def/` definitions → `describe()` →
> `*_model.json`) existed in earlier revisions of this sandbox (see git history); this branch is
> model-first: model JSON in, generated Java out.
