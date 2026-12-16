# Konzept: Projekt-Imports — Verlinken über Bundle-Namen (imports in .woodbundle.json)

**Status:** umgesetzt (v1) und gemergt auf `develop` (Merge `e359453` von `feature/project-imports`, plus `feature/bundle-duplicate-dialog` in `ae961a4`) — siehe `docs/working/PLAN_ProjectImports.md` (Phasen 1-5 erledigt). Umgesetzt: `BundleResolver`/`ResolvedBundle` + `BundleImport.item` (jc), `JsonBundle.open(mainFile, resolver, debug)` mit Wiring (jc), `EditBundle.open(mainFile, resolver)` (jce), `ProjectBundleResolver` + Öffnen über Projekt + Dialog (wjj), Shallow-Clone schreibt `imports` statt `../` + `ProjectImportsMaintenance.rewriteImporterNames` (wjj), Re-Open-Semantik (§9), Bundle-BAK-Stände als ISOLATED (§10), Clone-Dialog deep/shallow/mixed + Rename + Copy-as-Path/Show-in-Explorer. Hinweis: das File ging im develop-Merge 6432c0c verloren und wurde aus 9dab0f1 wiederhergestellt.
**Geltungsbereich:** jsonCasted (Loader + Resolver-Interface + Import-Objekt), jsonCasted_edit (EditBundle), WoodJsonJack (Projekt-Implementierung des Resolvers, Imports-Dialog, Clone).
**Baut auf:** `CONCEPT_ProjectView.md` §5 (Clone), §6 (Imports: Maven-Analogie), Cross-bundle-sharing-Entscheidung (namensbasiert, kein bundle-qualifiziertes Link-Syntax in v1); `JSON_BUNDLE.md` (Provider/Namensräume, Strategy B).
**Siehe auch:** `jsonCasted/src/de/jare/jsoncasted/model/abhaengige-modelle-konzept.md` — Modell-Imports (`JsonModelDescriptor.imports`) als Analogon zu Bundle-Imports; PUBLIC-Export eines Modells entspricht dem Bundle-Export auf Datei-Ebene.

**Entscheidungen (festgelegt):**

1. **Datei → Datei über Bundle-Grenzen hinweg wird gestrichen, ersatzlos.** Cross-Bundle-Verlinkung geschieht ausschließlich über das Feld `imports` in der Bundle-Strukturdatei `.woodbundle.json`. `_woodProviders[].filename` bleibt file-relativ und lokal (gleiches Bundle oder lockere Datei ohne eigenes Bundle) — es gibt kein `bundle`-Feld im Provider-Eintrag. In einer einzelnen JSON-Datei ist ein Fremd-Bundle-Verweis konzeptionell nicht vorgesehen.
2. **Das Projekt stellt ein Interface `BundleResolver` bereit. Das Bundle bekommt offiziell nur diesen Resolver injiziert, nicht das Projekt in aller Schönheit** (Dependency Inversion: der Loader hängt nur an der Schnittstelle, nicht am Projekt-Dokument).
3. **Der `imports`-Eintrag ist ein strukturiertes Objekt mit eigener Klasse** (Erweiterung von `BundleImport`): `{ "bundle": "base", "item": "x.json"?, "path": "../base"?, "version": "1.2"? }` — `bundle` ist die Identität des Links, `item` die Ressource innerhalb des importierten Bundles (default: dessen `main`), `path`/`version` bestimmen den Kanal. Damit ist die Auflösung des Imports strukturiert gewährleistet, nicht über lose String-Felder.

---

## 1. Ausgangslage (Ist-Zustand)

- `BundleImport { bundle, path?, version? }` existiert als strukturiertes Objekt (`WoodProjectDefinition`: `imports` als Liste von `BundleImport`), Kanäle: Reactor (`path`) vs. Dependency (`version`) vs. name-only.
- `BundleImportResolver.resolveImports(projectRoot, bundleFolder)` löst die Kanäle auf (PATH → PROJECT_LOCAL → ISOLATED-last-resort → REPOSITORY → UNRESOLVED) — wird aber **nur vom `BundleImportsDialog` (wjj) angezeigt**. Der Loader (`JsonBundle.open`, `EditBundle.open`, `WoodProxyResolver`) liest `getImports()` nirgends: Imports sind heute **view-only**, die Namensraum-Wiring ins Projekt fehlt.
- Shallow/Mixed-Clone hält nicht kopierte externe Items als file-relative `../`-Links auf die Original-Dateien (Sibling Convention); es wird **kein Import** in den Klon-Descriptor geschrieben.
- `_woodLink` ist `synonym::id`; Provider werden lokal pro Datei deklariert. Gleicher Synonym an anderer Datei derselben Namespace → Konflikt (Strategy B); über Bundle-Grenzen hinweg erlaubt.

## 2. Link-Modell

- **Identität ist der Bundle-Name, nie ein absoluter Pfad.** In committeten Dateien steht nur der Name; die physische Lage löst das Projekt zur Laufzeit über den `BundleResolver` auf.
- **Nur Bundle-Ebene:** `imports` im `.woodbundle.json` ist das einzige Cross-Bundle-Mittel. `syn::id` bleibt die Link-Syntax innerhalb des kombinierten Namensraums; ohne deklarierten Import existiert keine Cross-Bundle-Auflösung.
- **Namespace-Merge:** der Import hängt den Namensraum des importierten Bundles in den Resolution-Scope des fragenden Bundles ein. Der Merge-Punkt bleibt `JsonBundle.mergeIntoMain` / `WoodProxyResolver.mergeLinkingSets` — `syn::id`-Kollision über die gemergten Namespaces verweigert den Merge (Remedy: Reroll, nie silent overwrite).

## 3. BundleResolver — die Schnittstelle (neu, in jsonCasted)

```java
public interface BundleResolver {
    /** Auflösung eines Import-Eintrags;liefert Kanal + Bundle-Ordner oder unresolved mit Guidance. */
    ResolvedBundle resolve(BundleImport entry);
    /** Projekt-lokale Namenssuche in den live json-Partitionen. */
    Optional<File> findBundleByName(String name);
}

record ResolvedBundle(BundleImport entry, Channel channel, File bundleFolder, String problem) {}
```

- `JsonBundle.open(File mainFile, BundleResolver resolver)` als neue Overload; ohne Resolver verhält sich das Bundle wie heute (alle Imports UNRESOLVED, Laden nicht blockiert) — Standalone-Benutzung bleibt möglich.
- Implementierung `ProjectBundleResolver` liegt in wjj am Projekt-Dokument (`ProjectDocument`): `findBundleByName` scannt die live `json`-Partitionen; `resolve` wendet die Kanal-Reihenfolge an und materialisiert Repository/ISOLATED-Importe genau einmal in `.wood/cache/<name>/<version>/` (deep-copy, frozen).
- Das Bundle sieht nur `BundleResolver` — nicht `ProjectDocument`, nicht Partitionen, nicht Dateisystem-Details des Projekts.

## 4. Das Import-Objekt (eigene Struktur)

`BundleImport` wird um `item` erweitert und bleibt die eine strukturierte Quelle pro Import:

| Feld | Pflicht | Bedeutung |
|---|---|---|
| `bundle` | ja | Identität des Links — Bundle-Name (Descriptor-`name`), nie ein Pfad |
| `item` | nein | Ressource innerhalb des importierten Bundles (Datei aus dessen Descriptor-`files`); default: `main` |
| `path` | nein | Reactor-Hinweis, projekt-relativ; nur gültig wenn der aufgelöste Ordner wirklich `bundle` heißt (Mismatch = Konfliktfehler) |
| `version` | nein | Repository-Pin; materialisiert gefrorene Kopie aus `~/.wood/repository` bzw. Projekt-Cache |

Kanal-Regel (unverändert, jetzt mit `item`): `version` gesetzt → DEPENDENCY; sonst `path` gesetzt → REACTOR; sonst name-only → PROJECT_LOCAL. Genau ein Kanal, Validator meldet Mischformen. Auflösung des `item` gegen die `files` des Ziel-Descriptors; unbekanntes `item` → UNRESOLVED mit Guidance.

## 5. Auflösungs-Reihenfolge (binding)

1. **PROJECT_LOCAL**: Name in einer live `json`-Partition finden → Bundle-Ordner, `item` darin auflösen.
2. **PATH**: Reactor-Hinweis projekt-relativ auflösen, Name gegen Descriptor prüfen.
3. **REPOSITORY**: `version`-Pin → Cache-Stand materialisieren (einmalig, frozen).
4. **ISOLATED**: letzter Ausweg, nur FIND, materialisiert in den Cache — nie live (Phase-9-Regel).
5. **UNRESOLVED**: Name nicht im Projekt → Eintrag bleibt bestehen, markiert, siehe §6.

Keine transitive Auflösung: die Imports des importierten Bundles sind dessen eigene Wiring.

## 6. Unresolved-Policy — „nie alles zerstören“

Unresolved darf in keinem Lebenszyklus hart fehlschlagen oder Daten kosten:

- **Laden:** unresolved Imports/Items werden übersprungen und als `UnresolvedLink(bundle, item, reason)` in die Parse-Problems/Validation-Marker gelegt; der Rest des Bundles lädt normal. `_woodLink`s auf unresolved Synonyme bleiben dangling → Warnung, kein Fehler.
- **Anzeigen:** `BundleImportsDialog` zeigt UNRESOLVED mit Guidance; zusätzlich Marker an der betroffenen Stelle. Re-Resolution bei Projekt-Refresh (Bundle taucht auf) — kein Neustart.
- **Speichern:** Round-trip verbatim (Phase-8a-Regel für `_woodProviders` gilt sinngemäß für `imports`): unresolved Einträge werden nie gedroppt oder umgeschrieben.
- **Clone (Shallow/Mixed):** externe Items, die zu einem fremden Bundle gehören, werden als `imports`-Eintrag (Bundle-Name des Originals, ggf. `item`) in den Klon-Descriptor geschrieben — statt `../`-Pfad. Lockere externe Dateien (kein eigenes Bundle) bleiben file-relativ. Deep kopiert wie gehabt.
- **Rename/Duplicate/Reroll:** Bundle-Rename im Projekt aktualisiert die `bundle`-Felder aller Importer (projekt-weiter Descriptor-Scan); Duplicator erhält Import-Einträge; Reroll behandelt unresolved wie ISOLATED — außerhalb der Identity-World.
- **Diff/Model-View:** unresolved Links sind reine View-Sache; Diff gegen Disk bleibt uneingeschränkt möglich.

## 7. Migration & Kompatibilität

- Die bestehende `filename`-Form der Provider (inkl. `../`) bleibt voll gültig — keine Migration; die `bundle`-Ebene ist additiv.
- Alte Bundles ohne `imports`: unverändert byte-identical ladbar (Strategy B).

## 8. Offene Punkte — in v1 entschieden (umgesetzt)

1. Shallow-Clone bei bundle-geneigten externen Items: **ausschließlich Import**, kein file-relativer Fallback-Provider (sonst doppelte Wiring). Lockere externe Dateien (kein eigenes Bundle) bleiben file-relativ.
2. `item`-Links auf Nicht-Main-Dateien: **in v1 erlaubt**, default `main`. Import-Synonym: Bundle-Name für die Main, Datei-Basisname für Items.
3. Unresolved-UX: **Warnung + Dialog, kein Ghost-Node** — unresolved Imports landen als Warnings beim Öffnen (fastLog) und im `BundleImportsDialog` mit Guidance; Re-Resolution bei jedem Anzeigen des Dialogs.
4. Import auf ISOLATED-Bundle: **FIND-only** (wie heute) — materialisiert einmalig in `.wood/cache`, nie live gebunden.

---

## 9. Re-Open-Semantik — eine offene Datei wird nie zweimal geöffnet (umgesetzt, wjj 8037399)

Das Import-Konzept macht Doppel-Kopien gefährlich: ein zweiter, frisch geparster EditTree derselben Datei wäre eine eigene Welt — seine Links nehmen nicht an der Import-Wiring der offenen Session teil. Daher gilt:

- **Doppelklick / „Open" im Projektbaum** (`ProjectSidebar.openNode`, FILE und BUNDLE-Main): Ist die Datei bereits in einem Tab offen, wird **nur dieser Tab selektiert und angezeigt** (`WoodWindow.selectOpenTab`, kanonische Pfad-Identität über `WoodWindow.findByFile`). Es wird nichts neu geparst.
- **Explizites Öffnen** (File→Open JSON / Bundle→Open Bundle, `JackMainActions.loadJsonFile`/`loadJsonBundle`): Ist die Datei bereits offen, kommt eine **Warnung**, dass die Kopie als **ISOLATED** geöffnet wird — Legacy-Lane ohne `BundleResolver`, read-only, nimmt nicht am Import-System teil. Der explizite Neu-Open bleibt damit möglich (bewusste Zweitsicht), ist aber klar markiert.
- **Deps-Navigation** (`BundleSessionController.openProviderTree`): selektiert den offenen Tab ohne Warnung — Navigation darf nicht warnen.

ISOLATED ist damit die einheitliche Semantik für „zweite, nicht verdrahtete Sicht auf eine Datei": die bewusste Doppelkopie beim Öffnen ebenso wie die persistenten Stände aus §10/§11.

## 10. Bundle-BAK-Stände als ISOLATED (umgesetzt v1, wjj feature/project-imports)

Umgesetzt: `BundleBakStore` (Snapshot = self-contained deep copy nach `.wood/bak/<bundle>/<contentHash>/`, Stand-Name IST der content hash → Dedupe gratis, Pruning auf neueste 20 via `DEFAULT_KEEP`), Popup am Bundle („Snapshot (BAK) now“, „BAK stands...“ mit `BundleBakDialog`: Liste + „Open as ISOLATED“), isolierter Open über `JackMainActions.loadJsonBundleIsolated` (Legacy-Lane ohne Resolver, read-only — der Stand nimmt nicht an der Import-Wiring teil). Diff gegen Working tree über den bestehenden Diff-Mode der offenen Tabs.

Ursprüngliche Analyse (gültig geblieben):

**Ziel:** Bundles als Backup-Stände zwischenspeichern, um bei Fehlerentwicklung den früheren Stand als ISOLATED „nachschlagen" zu können.

**Vorhandene Anker:** `PartitionType.ISOLATED` (view-only, read-only, FIND-only, nie live gewired — `BundleImportResolver`), `.wood/cache/<name>/<version>/` (frozen stands, materialize-once), `.wood/tmp/base/` (`BaseSnapshotFiles` — heute pro *Datei* content-hash-basiert, Pruning max 200 Dateien / 7 Tage).

**Vorschlag:** Bundle-Ebene analog: komplettes Bundle (Descriptor + files) deep-copy nach `.wood/bak/<bundleName>/<timestamp|contenthash>/`, als temporäre ISOLATED-Partition (in-memory ins ProjectDocument, nicht persistiert) mounten. Öffnen read-only, Diff gegen Working tree über die bestehende Diff-View (BAK als theirs-Seite).

**Regeln:** BAK-Stand muss self-contained sein (deep copy wie `.wood/cache`), sonst danglen interne `syn::id`-Links — ISOLATED bindet nie live, also muss der Stand allein auflösbar sein. Pruning analog `MAX_BASE_FILES` (letzte N Stände pro Bundle), Duplikat-Erkennung über content hash des Folders.

**Offen:** Trigger (on save / on validation error / manuell „Snapshot jetzt"), UI (BAK-Liste im Bundle-Popup: „Öffnen als ISOLATED", „Diff gegen BAK").

## 11. Ausblick (Analyse, nicht umgesetzt): ISOLATED aus älteren git-Commits

**Ziel:** Stände aus der git-History als ISOLATED nachschlagen, sobald der Editor an git angebunden ist.

**Vorschlag:** gleicher frozen-stand-Rail wie `.wood/cache`: `git show <commit>:<pfad>` materialisiert nach `.wood/git/<commit-short>/<relpath>/`, Mount als ISOLATED-Partition — read-only, FIND-only, keine Wiring. Trennung: working tree = live json-Partition, git-Stände = ISOLATED. Diff git-Stand ↔ working tree über die bestehende Diff-View.

**Voraussetzung:** read-only Git-Adapter (libgit2/jgit oder `git`-CLI nur mit `show`/`ls-tree` — Schreiboperationen nie). **Akzeptiertes v1-Risiko:** Pfad-Mapping bei Renames (git folgt History, wir nicht) — der Diff zeigt die Abweichung.

---

## 12. Nebenerkenntnis (Analyse 2026-12-12, nicht umgesetzt): externes Modell vs. unsere Builder — Mehrstufigkeit

**Auslöser:** Bei externen `imports` besteht das Risiko, dass das importierte Bundle ein anderes Modell fährt als wir. Frage: Müssen importierte Objekte mit den Buildern des *externen* Modells in unsere LinkingSet aufgenommen und später mit unserem Modell deserialisiert werden? Muss der Builder Mehrstufigkeit (Modellwechsel über Bundle-Grenzen) beherrschen?

**Befund gegen den Code (jc/jce develop):**

1. **Ein Modell pro Session, nicht pro Ressource.** `JsonBundle.open(mainFile, resolver, debug)` (jc `JsonBundle.java:193`) parst alle registrierten Ressourcen — inklusive der import-gewirten — mit der *aufrufenden* Definition (`JsonSystem.of(main.getExpectedBox(), main)`, `JsonBundle.java:737`; `WoodProviderBox` trägt keinen eigenen Descriptor). Es gibt auf Parse-Ebene keine per-resource Modell-Adoption (`RootParser` liest `_woodModel` nicht aus).
2. **Edit-Layer übernimmt unser Modell aktiv.** `EditBundle.open(mainFile, resolver)` (jce `EditBundle.java:78`) konvertiert alle registrierten Ressourcen; Sub-Ressourcen *ohne* eigenes `_woodModel` bekommen via `adoptBundleModelFromMain` das Modell der Main (`:130-136`). Nur Ressourcen mit eigener Description adoptieren ihr Meta-Modell (`adoptMetaDescriptorIfDescription`, `:128`).
3. **Keine transitive Imports.** `BundleImportResolver` ist "strict by decision": *no transitive resolution* (`BundleImportResolver.java:33`) — die Imports des importierten Bundles werden nicht aufgelöst/registriert. Die Wiring-Closure (`enqueueWiredSynonyms`, `JsonBundle.java:792`) ist nur die transitive Hülle bereits *verdrahteter* Namespaces, kein Import-of-Import.
4. **BuilderService ist single-model.** Builder werden pro Typ innerhalb genau eines `JsonModelDescriptor` aufgelöst; ein Modellwechsel über Bundle-Grenzen hinweg (externes Modell für importierte Objekte) ist im Convert-Layer nicht vorgesehen.

**Konsequenz / Risiko (bestätigt):** Importierte Objekte landen mit **unserem** Modell in unserer LinkingSet und werden mit **unseren** Buildern deserialisiert — auch wenn das externe Bundle ein anderes Modell deklariert. Gleiche Modelle (Regelfall) sind unkritisch; unterschiedliche Modelle werden heute *nicht* erkannt und nicht mit externen Buildern behandelt — die Deserialisierung kann fehlschlagen oder falsch typisieren, ohne klaren Fehler.

**Optionen (zur Diskussion, nichts umgesetzt):**
- (a) Strikt: Import nur zulassen, wenn das importierte Bundle kein eigenes `_woodModel` trägt oder es identisch (Hash) zu unserem ist; sonst Warnung/refuse. Günstig, klar.
- (b) Mehrstufig: pro importierter Ressource deren eigenes Modell laden und beim Convert pro Ressource wechseln (Builder pro Namespace). Aufwändig: LinkingSet-IDs über Modelle hinweg, Builder-Wechsel in `BuilderService`, Zyklen über Bundle-Grenzen.
- (c) Mitte: importierte Ressourcen mit eigenem `_woodModel` einzeln konvertieren (Edit-Layer: `adoptMetaDescriptorIfDescription` tut das schon), aber LinkingSet/Link-Auflösung bleibt auf unserem Modell — Links in fremde Modelle typisieren als unser Feldtyp.

**Empfehlung v1:** (a) — Modell-Identität beim Wiring prüfen (Descriptor-Hash), abweichende Imports als Warning mit Guidance (konsistent mit unresolved-soft), (b) als Ausblick.

### TODO (§12, noch offen)

- [ ] Beim Wiring Modell-Identität prüfen: Hash des importierten Bundles' `_woodModel`/Descriptor gegen ours vergleichen; abweichend → Warning mit Guidance (unresolved-soft-Stil), nie still falsch typisieren (Option a).
- [ ] Entscheidung dokumentieren, ob Ressourcen mit eigenem `_woodModel` im Import erlaubt sind (Option c) oder ganz verweigert (a).
- [ ] Test: Bundle importiert Ressource mit anderem Modell → erwartete Warnung, Session öffnet trotzdem, Links danglen soft.
- [ ] Ausblick (b) Mehrstufigkeit (Builder pro Namespace) als eigenes Konzept ausarbeiten, wenn Bedarf besteht.
