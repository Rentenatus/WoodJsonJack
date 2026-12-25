# musterrk — Mock pattern for modular modeling with jc + wjj

Demonstration on a workbench (wjj project `sandbox/musterrk`, one project with three bundles):

- **RkSeed** (`json/rkSeedBundle`) — model `RkSeed`, almost only PUBLIC types (everything exportable/referenceable). Contains the **freely modeled enums** `TarifArt`, `ProduktArt`, `GewinnVerband` (`FreierEnumWert`/`FreierEnumBuilder`, no Java enum class) — as `permittedValues` (literal→name map) in the descriptor, PUBLIC, carried into Tarif/Produkt as EXTERNAL clones.
- **Tarif** (`json/tarifBundle`) — model `Tarif`, imports the publics of RkSeed (`importPublics`, default `SURFACE_ONLY`) → RkSeed types are **EXTERNAL** clones in Tarif. Own root `Tarif` is PUBLIC, `TarifBaustein` stays PROTECTED.
- **Produkt** (`json/produktBundle`) — model `Produkt`, imports RkSeed **and** Tarif → `Tarif` EXTERNAL, RkSeed/TarifRechner EXTERNAL (direct import), `TarifBaustein` DEEP_EXTERNAL. In wjj: model view (F6) colors EXTERNAL/DEEP_EXTERNAL turquoise.

## Layout

```
sandbox/musterrk/
├── pom.xml                          ← own Maven module, root = sandbox/musterrk
├── src/main/java/de/jare/musterrk/
│   ├── math/calculator/TarifRechner.java   ← mocked mathematics (parameters in, result out)
│   └── model/
│       ├── RkSeed.java, Tarif.java, TarifBaustein.java, Produkt.java, ProduktDetails.java
│       └── def/                     ← definitions (model: ImplTestDefinition in jc)
│           ├── RkSeedDefinition.java
│           ├── TarifDefinition.java
│           ├── ProduktDefinition.java
│           └── MusterRkGenerator.java      ← main: describe() + saveAs → json/<bundle>/<main>_model.json
├── .wood/project.json               ← wjj project "musterrk", one root ./json
└── json/
    ├── rkSeedBundle/   (.woodbundle.json, rk_seed.json, rk_seed_model.json)
    ├── tarifBundle/    (imports: rkSeedBundle)
    └── produktBundle/  (imports: rkSeedBundle, tarifBundle)
```

## Build & Generate

```bash
cd sandbox/musterrk
mvn -q compile exec:java    # writes rk_seed_model.json / tarif_model.json / produkt_model.json
```

The `*_model.json` files are marked `protected` in the bundles (read-only model description).
The main JSONs reference their respective model file via `_woodModel`; cross-bundle links show the
`bundleName::id` format (e.g. `"_woodLink": "tarifBundle::1"`).

> **Direction note:** `MusterRkGenerator` runs the **code-first** direction (Java POJOs → `describe()` →
> `*_model.json`, now in the C5 four-repo format with a `generators` map). The inverse **model-first**
> direction is wired too (branch `feature/musterrk-model-first`): `json/rkSeedBundle/gen/` holds the
> generator sets (`pojo`, `enum`, `strategy`), imported by the other bundles through their existing
> bundle imports; each `*_model.json` binds its level repos via `generators`
> (`classes→pojo`, `enums→enum`, `strategies→strategy`).

## Model-first generation (M2 OVERWRITE + M1a MERGE)

```bash
cd sandbox/musterrk
M2=/c/Users/Administrator/.m2/repository
CP="target/classes:$M2/de/jare/jsoncasted/jsoncasted/1.1.2/jsoncasted-1.1.2.jar"
java -cp "$CP" de.jare.jsoncasted.gen.engine.GenCli json/rkSeedBundle \
  --projectRoot=$PWD --targetRootM2=target/generated-sources/jsoncasted \
  --srcRootM1a=src/main/java --sidecarDir=json/rkSeedBundle/.gen
# likewise json/tarifBundle and json/produktBundle (their own target/src/.gen below the bundle)
# in wjj: Bundle menu → "Generate from Active Bundle..." or bundle popup → "Generate from bundle..."
```

- **M2** (`classesRepo` → `pojo`): WHOLESALE into `target/generated-sources/jsoncasted` — POJOs with
  fields/getters/setters, import side channel on.
- **M1a** (`enumsRepo` → `enum`, `strategiesRepo` → `strategy`): MERGE into `src/main/java` with sidecar
  base `json/<bundle>/.gen/<file>.base`. First run against an existing hand-written file is
  **additive-only** (nothing deleted/overwritten; `TarifRechner.calc()` stayed user-owned, conflicts
  reported as `KEEP_USER`). Later runs merge against the sidecar (status `OK`, idempotent).
  Note: the merge write normalizes declaration formatting (package line first) — bodies and comments
  survive verbatim.
- `TarifRechner` is registered via `JsonModel.addStrategy(...)` (not as a plain class), so `describe()`
  marks it `strategy` and the C5 write transform routes it into `strategiesRepo`.
- Import paths in `.woodbundle.json` are **project-relative** (`json/rkSeedBundle`), matching
  `BundleImportResolver.forProject`.
- Verified: all generated sources of the three bundles compile together (`javac` over the three
  M2 roots + the M1a enums/strategy).
