# Konzept: Validation-Marker als Ergebnisansicht der Suche

**Status: implemented (v1). Kein Commit.** Siehe §7 für die Umsetzungsnotizen.

## 1. Kernidee

Validation-Marker sind nichts anderes als eine **Ergebnisansicht der Suche**: statt nach
Begriffen wird nach Validierungsmeldungen gesucht. Die bestehende Suche
(`SearchToolbar` → `SearchResults` → `SearchResultPanel`) wird um eine allgemeine
**Message-Spalte** erweitert; bei Validierungsläufen stehen darin die Diagnostics
(Severity, Code, Message). Klick auf eine Zeile navigiert wie gehabt
(`selectNodeInTree`: Quell-Tab aktivieren, Node selektieren, scrollen).

Präzedenz existiert bereits: Parse-Problems werden über `ParseProblemsListener.onParseProblems`
als Pseudo-Suchergebnis (`new SearchResults("Parse problems: ...", nodes, source)`) in genau
dieselbe Ansicht gespielt (`SearchResultPanel.onParseProblems`, WoodWindow.java:216).

## 2. Message-Spalte in den Search Results (allgemein)

- `SearchResults` trägt optional eine Nachricht pro Ergebnis-Knoten:
  `Map<Long /*editId*/, String> messages` (neuer Konstruktor; Alt-Konstruktor delegiert mit
  leerer Map) + `getMessageFor(EditNode)`.
- `SearchResultPanel.SearchResultTableModel`: Spalte **„Message"** als 6. Spalte und **„File"**
  als 7. Spalte (`columnNames = {"Name","Value","Type","Status","Path","Message","File"}`,
  File-Spalte kam mit den Such-Scopes dazu, siehe CONCEPT_SearchScopes.md §5), `getValueAt`
  case 5 liest `currentResults.getMessageFor(node)` (leer für normale Suchen). Sortierung über
  `getNodeValueForColumn` cases 5/6 mitziehen; reine Datei-Treffer (node == null) liefern ihre
  Sortier-/Zellwerte aus dem Item (Name = letzter jsonPath-Schlüssel, Path = jsonPath, File = Dateiname).

## 3. ValidationMarkerBridge (wjj, `de.jare.tree.ui`)

- Runner: `EditValidationRunner` + `CoreEditValidatorContributor` (registriert u. a.
  `WoodLinkValidator` mit `woodlink.dangling`).
- Auslöser: History-Listener auf jedem Tab (`CMD_EXECUTED/UNDONE/REDONE` → debounced
  Re-Validierung des betroffenen Trees, ~1 s). Der betroffene Tab wird über die Event-Quelle
  (`HistoryEvent.getSource()` → `historyEditors`-Map in `WoodWindow`) aufgelöst, sodass auch
  Hintergrund-Tabs (z. B. Bundle-Propagierung) ihren eigenen Tree validieren; Fallback ist der
  aktive Editor. **Kein manueller „Validate"-Einstieg** (Menü/Action fehlt noch — optional).
- Ergebnis: `EditValidationResult` → pro Diagnostic ein Zeile: Swing-Node per
  `JackTreeModel.findNodeByIdAndRange`, Message-Text `"<SEVERITY> <code>: <message>"`,
  `SearchResults("Validation: N errors, M warnings", nodes, sourceEditor, messages)` →
  `searchResultPanel.onSearch(null, results)` + Tab-Wechsel ins Search-Result-Tab
  (gleiches Muster wie Parse-Problems, WoodWindow.java:211-224).
- `source` = der Tab-Editor des validierten Trees (über die Event-Quelle via
  `historyEditors`-Map, s. o.). **Bundle-Zugehörigkeit
  ist damit sauber aufgelöst**: Klick wechselt in den richtigen Tab
  (Per-Row-Source in `SearchResultPanel`, Fallback result-weites source).

## 4. Bundle-Regeln (geprüft, siehe Analyse)

- Ein Bundle = eigene EditTrees pro Ressource; `resolveLink`/`findByPath` sind pro Bundle —
  keine Mehrdeutigkeit bei Links. In wjj ist ohnehin nur **ein** Bundle gleichzeitig offen
  (`WoodWindow.openBundle` schließt das vorherige).
Dieselbe Datei unter zwei Synonymen im selben Bundle → zwei Trees, `treesByPath` hält den
  letzten; Marker-Dedup optional über (originFile, code, message, nodePath).
- **False-Positive vermeiden:** `WoodLinkValidator` meldet tree-lokal `woodlink.dangling`;
  Cross-Provider-Links, die `EditBundle.resolveLink` auflöst, sind aber valide. Die Bridge
  filtert `woodlink.dangling`-Diagnostics heraus, deren Link im Bundle auflösbar ist.
- **Bekanntes Limit (dokumentiert, nicht gelöst):** Change-Journal liegt unter
  `journalFor(file)` — dieselbe Datei in zwei Tabs (standalone + Bundle-Mitglied) teilen sich
  eine Journal-Datei, letzter Save gewinnt.

## 5. Baum-Dekoration (Folgestufe, optional v1)

Pro Node worst Severity aus `EditValidationResult.getByNode(node)` in den Tree-Renderer
(analog EditStatus bei Parse-Problems). In v1 nur Ergebnisansicht + Message-Spalte.

## 6. Umsetzungsschritte

1. `SearchResults`: messages-Map + Getter; `SearchResultPanel`: Message-Spalte (TableModel +
   Sort-Pfad).
2. `ValidationMarkerBridge`: validate(tree) → SearchResults mit Messages; Dangling-Filter via
   Bundle; History-Debounce; Unit-Test ohne UI (`validateTree` liefert SearchResults direkt).
3. Wiring in `WoodWindow`: Bridge pro Tab-History registrieren, Ergebnisse ins
   SearchResultPanel + Tab-Wechsel.
4. Tests: `ValidationMarkerBridgeNGTest` (dangling this::99 → Zeile mit Message; Bundle-Fall
   dep::5 → gefiltert; Message-Spalte im Panel), registriert in `wjj_testng.xml`.
5. Suiten laufen lassen (wjj/harness/jc/jce).

## 7. Umsetzungsnotizen (Abweichungen / Funde)

- `EditValidationRunner.validate(tree, null)` lieferte bisher ein leeres Ergebnis (Descriptor-
  Gate) — Tree-Validatoren brauchen den Descriptor nicht (null-guarden selbst). Runner angepasst:
  Tree-Validatoren laufen jetzt auch ohne Descriptor, Node-Validatoren weiterhin nur mit.
- Der Runner-Konstruktor registriert den `CoreEditValidatorContributor` bereits selbst —
  erneutes `addContributor` (identity-equals) doppelte alle Diagnostics. Bridge nutzt den
  nackten Konstruktor.
- Message-Spalte: `SearchResults` trägt `Map<editId, message>` (Alt-Konstruktor kompatibel),
  Panel zeigt 7 Spalten (… „Message“, „File“ — File kam mit den Such-Scopes dazu), leer bei
  normalen Suchen. Datei-Treffer (node == null) rendern null-sicher aus dem Item
  (Regression-Test in `SearchScopesNGTest.resultPanelRendersFileHitRowsAndSortsThemWithoutNpe`).
- Bridge filtert `woodlink.dangling`, wenn `EditBundle.resolveLink` den Link auf Session-Ebene
  auflöst (Cross-Provider ist tree-lokal „dangling", im Bundle valide).
- Wiring: `WoodWindow` hängt die Bridge als HistoryListener an jeden Tab (debounced 1 s,
  `flush()` für Tests) und an `searchResultPanel` + Tab-Wechsel (gleiches Muster wie
  Parse-Problems).
- Tests 5/5; Suiten: wjj 270/270 (inkl. Search-Scopes-Tests), harness 183/185 (2 bekannt
  pre-existing), jc 214/214, jce 231/231. Baum-Dekoration (Severity-Färbung) bleibt Folgestufe (§5).
