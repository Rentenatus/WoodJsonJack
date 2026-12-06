# Konzept: Such-Scopes (Active tab / Bundle / Project) mit Per-Row-Navigation

**Status: implemented (v1). Kein Commit.** Umsetzungsnotizen in §7.

## 1. Ausgangslage

`SearchToolbar.performSearch` scannt nur den aktiven Tab (eine `JackTreeModel`).
`SearchResults` trägt einen einzigen `source`-Editor für alle Zeilen — korrekt für
Active-tab-Suche und Parse-Problems, falsch für Multi-Scope-Suchen, deren Zeilen aus
verschiedenen Trees/Dateien stammen.

## 2. Per-Row-Navigation (Schlüsseländerung)

Neues Zeilenmodell — statt paralleler Maps ein Item pro Zeile mit Fallback-Kette
(nicht "Doppelmoral", sondern saubere Vererbung: Item-Eintrag gewinnt, sonst Default):

```
SearchResultItem { DefaultMutableTreeNode node; String message;
                   TreeFocusComponent source;   // null → results.defaultSource
                   File file;                   // null → editor-basierte Navigation
                   List<String> jsonPath; }     // für file-Hits: member-key-Pfad
SearchResults { String searchText; List<SearchResultItem> items;
                TreeFocusComponent defaultSource; }
```

- Alt-Konstruktor `SearchResults(text, List<DefaultMutableTreeNode>, source)` bleibt und baut
  Items ohne Extras — alte Aufrufer (aktive Suche, Parse-Problems, Validation-Marker) laufen
  unverändert mit defaultSource.
- `getResults()` liefert weiter die Knoten-Liste (Kompatibilität), `getMessageFor(node)` liest
  aus dem Item.
- Navigation (`SearchResultPanel`, Doppelklick auf Zeile): Item mit `file != null` → Datei
  öffnen (bzw. vorhandenen Tab nutzen) und per `jsonPath` selektieren; sonst
  `item.source != null ? item.source : results.defaultSource` → Tab aktivieren, per editId
  selektieren, scrollen (heutige Rails).

## 3. Dedup-Regeln (Doppeltreffer vermeiden)

Schlüssel ist der **canonical file path**:
- Datei ist als Tab offen → die Live-Version gewinnt (ungespeicherte Edits inklusive), der
  Datei-Scan liefert keinen zweiten Treffer.
- Navigation: bevor ein neuer Tab geöffnet wird, wird in `editorFiles`/`editorTrees` nach einem
  bestehenden Tab derselben Datei gesucht — gefunden → dieser Editor als Source, kein neuer Tab.
- Bundle-intern: zwei Synonyme auf dieselbe Datei → erste Registrierung gewinnt (`treesByPath`).

## 4. Scopes

Scope-Combo in der `SearchToolbar`: **Active tab** (Default, heutiges Verhalten) / **Bundle** /
**Project**.

- **Bundle:** alle Trees des offenen `EditBundle` (main + Synonyme) scannen — alles im Speicher,
  synchron, vernachlässigbar teuer. Supplier wird von `WoodWindow` verdrahtet
  (`bundleEditors()`: Tab-Editoren deren Tree im Bundle ist). Pro Zeile: source = Tab-Editor,
  file = Tab-Datei.
- **Project:** Dateien aus `ProjectDocument.getRoots()` → Partitionen → rekursiv `*.json`
  (Cap: max. Dateianzahl/Größe, Rest ins FastLog). Pro Datei: Tab offen → live scannen;
  sonst **transienter DOM-Scan** (`JsonParserService.parse` → `JsonNode`-Walk, DOM danach
  verworfen — kein EditTree, kein Sidecar; konform zur Layer-1-Entscheidung). Kriterien-Matching
  am DOM: name = member key, value = Knotentext, type = `_class`; editStatus nur für offene Tabs.
  Hit = Item mit `file` + `jsonPath`.
- **Progress + Cancel (ab Project):** `SwingWorker<SearchResultItem, SearchResultItem>` —
  `doInBackground` iteriert Dateien, `isCancelled()` pro Datei, `publish()` je Treffer;
  `process()` ist bewusst leer — die Tabelle aktualisiert sich gesammelt in `done()`;
  ProgressBar (max = Dateianzahl) + Cancel-Button in der SearchToolbar, nur während
  Project-Suche aktiv. Bundle bleibt synchron. Dateien über den Caps (2000 / 64 MB) werden
  übersprungen (kein Log-Eintrag).

## 5. Anzeige

Zusätzliche Spalte **„File"** (7 Spalten: Name, Value, Type, Status, Path, Message, File) —
bei Bundle/Project der Dateiname der Zeile; bei Active-tab fällt die Spalte auf die Datei des
aktiven Tabs zurück (`originFile`, leer nur bei nicht dateigestützten Trees). Reine Datei-Treffer
(node == null) zeigen in Name/Path die jsonPath-Segmente. History/Sort/Clear unverändert
(Sortierung null-sicher über die Items).

## 6. Umsetzungsschritte

1. `SearchResultItem` + `SearchResults`-Refactor (defaultSource-Fallback) + Panel (Item-Tabelle,
   File-Spalte, Row-Navigation, `FileNavigationHandler` für file-Hits).
2. Scope-Combo + Bundle-Suche in `SearchToolbar` (+ Supplier-Verdrahtung in `WoodWindow`).
3. Project-Suche: Worker + Progress + Cancel + transienter DOM-Scan + Dedup + Navigation
   (open-or-reuse Tab, jsonPath-Auflösung).
4. Tests: `SearchScopesNGTest` (Fallback-Kette, Bundle-Scope mit per-row source, Project-Scope
   mit Tab/File-Hits und Dedup, File-Spalte), registriert in `wjj_testng.xml`; Suiten laufen lassen.

## 7. Umsetzungsnotizen

- Item-Schnitt wie im Konzept: `SearchResultItem` (node, message, source, file, jsonPath);
  `SearchResults.ofItems(...)` (Factory statt Konstruktor wegen Erasure), Alt-Konstruktoren
  bauen Items mit Default-Verhalten. Fallback-Kette im Panel: `item.source` → `results.source` →
  aktiver Editor; file-Hits über `FileNavigationHandler` (`WoodWindow.openFileAndSelect`:
  Tab wiederverwenden wenn Datei offen, sonst öffnen, jsonPath per Kind-Namen auflösen).
- Scope-Combo in der `SearchToolbar` (ACTIVE_TAB/BUNDLE/PROJECT); `runSearch` package-private für
  Tests. Bundle-Scope synchron über `WoodWindow.bundleEditors()`; Project-Scope als
  `ProjectSearchWorker` (SwingWorker) mit ProgressBar + Cancel in der Toolbar, Caps
  (2000 Dateien / 64 MB), transienter DOM-Scan pro geschlossener Datei (DOM danach verworfen),
  Dedup per canonical path (offener Tab gewinnt).
- Panel: 7 Spalten (… Message, File); Doppelklick navigiert per Row-Item (Datei-Hits über
  `FileNavigationHandler`, node == null). TableModel arbeitet item-basiert — Datei-Treffer
  rendern und sortieren null-sicher (Name/Path aus jsonPath, File aus item.file; Regression-Test
  `resultPanelRendersFileHitRowsAndSortsThemWithoutNpe`).
- `ProjectSearchWorker.process()` ist leer — Live-Update der Tabelle erst in `done()`
  (Abweichung zum Konzept §4); Dateien über den Caps werden ohne Log übersprungen.
- Tests 6/6 (`SearchScopesNGTest`). Suiten: wjj 270/270, harness 183/185 (2 bekannt pre-existing),
  jc 214/214, jce 231/231.
