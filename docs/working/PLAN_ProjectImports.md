# Plan: Umsetzung Projekt-Imports (Bundle-Imports als echte Wiring)

**Branch:** `feature/project-imports` — **in develop gemergt** (Merge `e359453`); dieser Plan ist abgeschlossen (alle Phasen erledigt, siehe §2).
**Konzeptbasis:** `docs/concepts/CONCEPT_ProjectImports.md` (Entwurf, Entscheidungen §0-§7 festgelegt).
**Regel:** schrittweise pro Phase — Code, Tests grün, Commit; dann nächste Phase. Vor jedem Commit `git diff` prüfen.
**Build-Reihenfolge (Snapshot-Kette):** jc `mvn clean test` + `mvn install -DskipTests` → jce `mvn clean test` + `mvn install -DskipTests` → wjj `mvn clean test`. Neue Testklassen in `test_assets/jce_testng.xml` bzw. `test_assets/wjj_testng.xml` eintragen.

---

## 0. Ist-Zustand (verifiziert gegen Code)

- `BundleImport { bundle, path?, version? }` in jc `de.jare.jsoncasted.project` — Kanäle Reactor/Dependency, noch **kein `item`-Feld**.
- `BundleImportResolver.resolveImports(projectRoot, bundleFolder)` löst Kanäle auf (PATH → PROJECT_LOCAL → ISOLATED-FIND → REPOSITORY → UNRESOLVED) — wird **nur vom `BundleImportsDialog` (wjj) angezeigt**, nirgends vom Loader gelesen. Imports sind heute view-only.
- Die Wiring-Lane existiert in jc bereits, wird von wjj aber **nicht benutzt**: `JsonBundle.open(mainFile, mainNamespace, providerNamespaceResolver, debug)` (JsonBundle.java:150), `JsonBundle.wire(importing, imported)` (JsonBundle.java:178), `JsonBundle.acquire(namespace, synonym, file, debug)` (JsonBundle.java:706). grep in wjj: kein `wire(`/namespaced-open-Aufruf.
- `EditBundle.open(mainFile)` (jce, EditBundle.java:63) nutzt die Legacy-Lane (alles DEFAULT_NAMESPACE) und liest `imports` nicht.
- wjj öffnet Bundles an zwei Stellen: `ProjectSidebar.java:739` (`EditBundle.open(mainFile)`) und `JackMainActions.java:129`. `ProjectFileService` (jc) hat `loadBundleDescriptor(bundleFolder)` / `getBundleDescriptorFile`; `BundleDescriptor` trägt `name`, `main`, `files`, `imports`.
- Shallow/Mixed-Clone schreibt nicht kopierte externe Items als file-relative `../`-Links (Sibling Convention), **keinen Import**.

## 1. Ziel

`imports` in `.woodbundle.json` wird zur echten Wiring: Beim Öffnen eines Bundles im Projekt werden importierte Bundles über ihren **Namen** (nie absoluten Pfad) aufgelöst, deren Dateien in eigenen Namespaces registriert und per `wire()` verknüpft, sodass `syn::id`-Links über Bundle-Grenzen auflösen. Unresolved bleibt weich (Marker + Dialog, nie Datenverlust, Round-trip verbatim).

## 2. Phasen (Stand: alle umgesetzt, Branch feature/project-imports)

- Phase 1 (jc): erledigt — Commits c28c6fb + e0d76f0, jc 257/257 grün.
- Phase 2 (jce): erledigt — Commit c597cc5, jce 287/287 grün.
- Phase 3 (wjj): erledigt — Commit a859294, wjj grün (inkl. Fix des pre-existing ModelViewController-Regression).
- Phase 4 (wjj): erledigt — Commit fde2d77, wjj 290/290 grün.
- Phase 5: Doku + Voll-Regression (dieser Commit).

-- Old section --

### Phase 1 — jc: Resolver-Schnittstelle + `item` + Wiring-Overload
1. `BundleImport` um `item` (optional, default = `main` des Ziel-Descriptors) erweitern — additiv, alte Descriptor bleiben byte-identical ladbar. Kanal-Logik (`isReactor`/`isDependency`) um `item` ergänzen; Mischformen weiterhin Validator-Fehler.
2. Neues Interface `de.jare.jsoncasted.project.BundleResolver` + `record ResolvedBundle(BundleImport entry, Channel channel, File bundleFolder, String problem)` gemäß Konzept §3. `Channel` aus `BundleImportResolver` exponieren (public enum heute schon vorhanden) und `BundleImportResolver` gegen die Schnittstelle heben: `resolveImports` bleibt, zusätzlich `resolveOne(projectRoot, entry)` public, damit wjj den Resolver wiederverwenden kann.
3. `JsonBundle.open(File mainFile, BundleResolver resolver, JsonDebugLevel debug)` — neuer Overload: liest den Descriptor des Bundle-Ordners (`ProjectFileService.loadBundleDescriptor`), löst jeden Import über den Resolver, registriert die Dateien des importierten Bundles per `acquire(importedNamespace, synonym, file, debug)` und ruft `wire(bundleName, importedName)`. Unresolved: Eintrag bleibt, landet als `UnresolvedLink(bundle, item, reason)` in den Warnings/Parse-Problems; Laden wird **nicht** blockiert. Ohne Resolver (bestehender Overload) bleibt Verhalten byte-identical.
4. Tests (jc, testng.xml-Eintrag): Kanal-Reihenfolge, `item`-Auflösung gegen `files`, unresolved weich, `syn::id` cross-namespace nach `wire()`, ID-Kollision über Namespaces → Fehler (nie silent overwrite), Round-trip `imports` verbatim.

### Phase 2 — jce: EditBundle mit Resolver
1. `EditBundle.open(File mainFile, BundleResolver resolver)` — parst zuerst über die Wiring-Lane (Phase 1), konvertiert dann wie heute; `resolveLink(qualifiedLink)` (EditBundle.java:317) löst cross-namespace über die gewirte Struktur auf. Unresolved Imports → Warnings des EditBundle, dangling `_woodLink` → Warnung, kein Fehler.
2. Tests (jce, jce_testng.xml): cross-bundle `resolveLink` auf `syn::id`, unresolved Link bleibt dangling mit Warnung, Session ohne Resolver unverändert.

### Phase 3 — wjj: ProjectBundleResolver + Projekt-Öffnen + Dialog
1. `ProjectBundleResolver implements BundleResolver` in wjj (`de.jare.tree.ui.project`): `findBundleByName` scannt die live `json`-Partitionen des Projekts (Logik aus `BundleImportResolver.findProjectLocalBundle` wiederverwenden/exportieren); `resolve(entry)` wendet die Kanal-Reihenfolge an und materialisiert REPOSITORY/ISOLATED genau einmal gefroren nach `.wood/cache/<name>/<version>/`. Das Bundle sieht nur das Interface, nie das ProjectDocument.
2. Öffnen aus dem Projekt mit Resolver verdrahten: `ProjectSidebar.java:739` und `JackMainActions.java:129` rufen den neuen Overload mit `ProjectBundleResolver(projectRoot)`. Standalone-Öffnen (ohne Projekt) bleibt ohne Resolver.
3. `BundleImportsDialog` von lokaler `resolveImports`-Anzeige auf den Resolver umstellen; UNRESOLVED mit Guidance + Marker an der betroffenen Stelle; Re-Resolution bei Projekt-Refresh (Bundle taucht auf) ohne Neustart.
4. Tests (wjj, wjj_testng.xml): Fixture `sandbox/project001` um ein zweites Bundle + `imports`-Eintrag erweitern; Test: Projekt-Öffnen wired Cross-Bundle-Link, unresolved bleibt Marker, Re-Resolution nach Refresh.

### Phase 4 — wjj: Clone- und Rename-Integration
1. Shallow/Mixed-Clone: externe Items, die zu einem fremden Bundle gehören, als `imports`-Eintrag (Bundle-Name des Originals, ggf. `item`) in den Klon-Descriptor schreiben — **ausschließlich Import, kein `../`-Fallback** (offener Punkt 1, Konzept §8.1). Lockere externe Dateien (kein eigenes Bundle) bleiben file-relativ.
2. Bundle-Rename im Projekt: `bundle`-Felder aller Importer projektweit aktualisieren (Descriptor-Scan), Duplicator übernimmt Import-Einträge, Reroll behandelt unresolved wie ISOLATED.
3. Tests: Clone schreibt Import statt `../`, Rename rewired Importer, Round-trip unresolved verbatim.

### Phase 5 — Doku + Regression
1. `CONCEPT_ProjectImports.md` Status „Entwurf" → „umgesetzt (v1)", §8 offene Punkte mit Entscheidung vermerken. `JSON_BUNDLE.md` (Provider/Namensräume) um die Import-Wiring ergänzen.
2. Voll-Regression: jc → jce install → wjj tests grün; `git diff` vor jedem Commit.

## 3. Offene Punkte — Entscheidung für v1 (Vorschlag, im Plan festgezogen)

1. Shallow-Clone: **ausschließlich Import**, kein file-relativer Fallback-Provider für bundle-fremde Items.
2. `item`-Links auf Nicht-Main-Dateien: **in v1 erlaubt**, default `main`.
3. Unresolved-UX: **Marker + Dialog, kein Ghost-Node** im Tree.
4. Import auf ISOLATED-Bundle: **FIND-only** (wie heute), nie live binden.

## 4. Risiken

- **Snapshot-Kette:** jc/jce-Änderungen müssen vor wjj-Tests installiert sein (`mvn install -DskipTests`), sonst baut wjj gegen alten Stand.
- **ID-Kollisionen über gemergte Namespaces:** `wire()` verweigert den Merge hart (Konzept §2) — UI-seitig muss der Reroll-Flow als Remedy angeboten werden, sonst „kaputtes" Bundle nach Clone.
- **Zyklische Imports:** keine transitive Auflösung (Konzept §5) — A importiert B, B importiert A ist erlaubt, löst aber nicht rekursiv auf; Dependency-Cycle-Erkennung greift wie heute.
- **Repaint/Refresh:** Re-Resolution bei Projekt-Refresh darf offene Sessions nicht invalidieren — analog `JsonBundle.acquire` reuseChecked (warn + keep).
