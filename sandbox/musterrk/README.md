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

> **Direction note:** this generator runs the **code-first** direction (Java POJOs → `describe()` →
> `*_model.json`). The inverse model-first direction (edit `*_model.json` in the wjj model editor →
> POJO codegen into `src-gen/`) is the open artifact-generation step — see
> `../../docs/concepts/artifact-generation.md`.
