# Konzept: Model View — dritter Right-Pane-Modus (Modellverständnis)

**Status:** vollständig umgesetzt und gemergt auf `develop` (Phase 1: Modus-Trias + Banner + Model-Tree + Selektion links→rechts + shared Cache; Phase 2: inverses Highlighting rechts→links via Multi-Selektion + Descriptor-Index-Maps typeName/fieldName; wjj-Suite 309/309).
**Geltungsbereich:** WoodJsonJack (`src/de/jare/tree/ui`), rechte Seite des Dual-Tree-Containers
**Baut auf:** `CONCEPT_TreeDiffView.md` (DIFF-Modus des rechten Pane), `CONCEPT_ObjectPane_WoodLinks.md` §11 (DEPENDENCIES-Modus)
**Entscheidungen (festgelegt):**
1. Der rechte Model-Tree zeigt die **Description-Datei** (editierbare Quelle, konsistent mit dem Editor-Ansatz) — geladen als eigener `EditTree`.
2. Inverses Highlighting (Klick rechts → alle Vorkommen links) ist **Phase 2**.
3. **MODEL und DIFF schließen sich gegenseitig aus** („es kann nur einen geben“); zum Diffen kommt man jederzeit zurück (Modus-Historie / `rediff()`).

---

## 1. Ausgangslage (Ist-Zustand auf develop)

Der rechte Pane von `JackEditTreeContainer` (`ui/JackEditTreeContainer.java:23`) hat heute zwei Modi, **pro Tab**:

| Modus | Schalter | Controller | Inhalt rechts |
|---|---|---|---|
| DEPENDENCIES (Default) | Link-Checkbox (`toggleLinkView`, Z.441) | `DependenciesPaneController` + `DependenciesLinkOverlay` + Statuslabel | Link-Ziel als Tree; Selektion links → Debounce (2 s) → `syncNow()` → `right.setModel(new JackTreeModel(result.tree()))` + `selectIn(right, target)` (`DependenciesPaneController.java:266-280`) |
| DIFF | Diff-Checkbox (`onDiffToggle`) | `DiffViewController` + rotes Banner (Report/Take all/Re-diff/Close) | `deepCopy` des Gegenstücks; Selection-Coupler mit `syncingSelection`-Guard (Z.397-404) |

Sichtbarkeitslogik heute: `dependencies = paneVisible && !diffOpen` (Z.221) — während ein Diff offen ist, ist DEPENDENCIES pausiert.

**Vorhandene Bausteine, die das Feature direkt nutzt:**

- Model-Tree laden: `JsonTreeConverter.fromJsonFile(File)` (jce `editor/core/JsonTreeConverter.java:59`) erzeugt einen standalone `EditTree`; `EditTree.getDescriptionFilePath()` (jce `editor/core/EditTree.java:1106`) liefert den Pfad; Auto-Load-Vorbild in `JackMainActions.loadJsonFile` (`ui/JackMainActions.java:86-94`).
- In JTree hängen: `new JackTreeModel(editTree)` (`control/model/JackTreeModel.java:29`), Selektion via `findNodeById` (Z.133) / `selectIn` (DependenciesPaneController).
- Read-only rechter Tree: `rightTree.setReadonly(true)` ist bereits im Container-Constructor gesetzt (Z.75).
- Mapping Instanz → Deklaration existiert in jce: `EditNodeObject.getJsonType(): JsonTypeDescriptor` (`EditNodeObject.java:336`), `EditNodeProperty.getJsonField(): JsonFieldDescriptor` (`EditNodeProperty.java:182`); Namen über `JsonTypeDescriptor.getTypeName()` / `JsonFieldDescriptor.getFieldName()`.
- Cross-Tab-/Datei-Navigation existiert: `WoodWindow.openFileAndSelect` (Z.420), `SearchResultPanel.selectNodeInTree` (Z.497).

## 2. Kernidee

Dritter Modus **MODEL** im rechten Pane:

- **Links** der Instance-Tree des aktiven Tabs (mit geladenem `JsonModelDescriptor`).
- **Rechts** die **Description-Datei als eigenes Modell** — eigener `EditTree`, read-only, im rechten Pane.
- **Klick/Selektion links** auf einen Knoten mit Typ oder Feld → die Deklaration wird **rechts selektiert** (plus Scroll + kurzer Highlight).

Damit liest man das Dokument (links) und sein Modell (rechts) nebeneinander — „Modellverständnis“ ohne Tab-Wechsel.

## 3. Modus-Modell

`enum PaneMode { DEPENDENCIES, DIFF, MODEL }` pro `JackEditTreeContainer` (weiterhin pro Tab, nie global).

Transitionen:

```
DEPENDENCIES ──model an──▶ MODEL
MODEL ──model aus / close──▶ DEPENDENCIES (oder lastMode, s. u.)
DEPENDENCIES ──diff an──▶ DIFF          (heute so)
DIFF ──diff aus / close──▶ DEPENDENCIES (heute so)
DIFF ──model an──▶ MODEL   (schließt DIFF; Diff-Kontext bleibt im DiffViewController erhalten → rediff()/Diff-Checkbox holt ihn zurück)
MODEL ──diff an──▶ DIFF    (schließt MODEL)
```

„Zum Diffen zurückkommen“: Beim Öffnen von MODEL wird ein offener DIFF geschlossen, aber **nicht zerstört** — `DiffViewController` behält `oursTree/theirsRoot/kind` und `rediff()` (bzw. erneutes Anhaken der Diff-Checkbox) stellt den Diff wieder her. Umgekehrt schließt das Öffnen von DIFF ein aktives MODEL (zurück zu DEPENDENCIES oder lastMode). Es ist also immer nur **ein** Overlay-Modus (DIFF oder MODEL) aktiv; DEPENDENCIES ist der Default/Fallback.

Sichtbarkeit: heute `dependencies = paneVisible && !diffOpen` → erweitern zu `dependencies = paneVisible && !diffOpen && !modelOpen`; analog `modelOpen` steuert Banner + rechten Pane.

## 4. Model-Tree rechts (Description-Datei als Quelle)

1. Pfad: `leftEditTree.getDescriptionFilePath()`; falls `null` → zuerst **Bundle-Model-Check** (`isBundleModelTree`): Ist der linke Tab selbst das Bundle-Model (Description als Sub-Ressource geöffnet — Meta-Descriptor via `adoptMetaDescriptorIfDescription` adoptiert, `getDescriptionFilePath()==null`, und der Tree in den Bundle-Synonymen via `findBySynonym` identifizierbar), wird das **datei-lose Meta-Model** gezeigt: Meta-Descriptor (`JsonModelDescriptorDefinition.getInstance().getModel().getOrCreateDescriptor()`) per `JsonObjectWriter.writeToString(meta, def, def.getRootClass())` in-memory serialisiert und via `JsonTreeConverter.fromJsonString(json, "meta")` als EditTree rechts geladen, Banner „MODEL: meta-model (in-memory)“ — ganz ohne Datei. Sonst **Bundle-Fallback**: Description des Bundle-Main-Trees (`EditBundle.getMainTree().getDescriptionFilePath()`, aufgelöst gegen dessen Origin-Datei) — ein Sub-Ressourcen-Tab trägt kein eigenes `_woodModel`. Falls danach immer noch kein Descriptor → MODEL nicht verfügbar, Banner „keine Description“. Relative `_woodModel`-Pfade lösen gegen die Origin-Datei auf (`WoodElementResolver.findDescriptionFile`), nicht gegen das CWD.
2. Laden: `modelEditTree = JsonTreeConverter.fromJsonFile(descrFile)`; `right.setModel(new JackTreeModel(modelEditTree))`; `rightTree.setReadonly(true)` (bestehend).
3. **Cache:** `Map<String canonicalPath, EditTree>` (in `WoodWindow` oder `BundleSessionController`), Key = kanonischer Pfad; beim Öffnen mtime prüfen und bei Änderung neu laden (Invalidierung beim Speichern der Description über `SaveFileActions` sowieso). Gleiches Modell bei wiederholtem Öffnen → nur Selektion, kein Rebuild (analog `DependenciesPaneController.apply`: „swap only when the right pane does not already show the target's tree“).
4. **Banner** (analog `diffBanner`, Z.88-119): Badge „MODEL“, Label mit Description-Dateinamen, Close-Button „x“ → zurück zu `lastMode` (Default DEPENDENCIES). Divider schmal wie im Dependencies-Modus (`EXPANDED_DIVIDER_SIZE = 2`).
5. Editieren des Modells: rechts read-only; zum Bearbeiten eigener Tab via `openFileAndSelect(descrFile, …)`.

## 5. Selektion links → rechts (Phase 1, Kernmechanik)

Selection-Listener auf dem leftTree (wie `DependenciesPaneController.activate()`, gleicher Debounce `DEFAULT_SYNC_DELAY_MS = 2000`):

- `EditNodeObject` mit `getJsonType() != null` → Ziel im Model-Tree: Node, dessen Name == `jsonType.getTypeName()` (Typ-Deklaration).
- `EditNodeProperty` mit `getJsonField() != null` → Ziel: Node mit Name == `jsonField.getFieldName()`, bevorzugt unter dem Parent-Typ-Node (`parentObject.getJsonType().getTypeName()`).
- Knoten ohne Typ/Feld (Wert-Node, Objekt ohne aufgelöstem Typ) → rechts keine Selektion, Statuslabel „kein Typ/Feld am Knoten“.

Umsetzung: `selectInRight(declaration)` + `scrollPathToVisible`, **`syncingSelection`-Guard** gegen Feedback-Loops (Vorbild `DiffViewController` Z.397-404). Die **sanfte Verbindungslinie auf der Glaspane** (`DependenciesLinkOverlay`, `layeredPane`) wird mitverwendet: im MODEL-Modus zeichnet sie von der linken Instanz zur rechten Deklaration (`ModelViewController.modelLineEndpoints`, `currentLeft`/`currentDecl`; `JackEditTreeContainer.updateDependenciesMode` aktiviert das Overlay für `dependencies || modelOpen`).

Namens-Match ist v1; in der Implementierungsphase prüfen, ob der Model-Tree selbst einen Descriptor trägt (`modelTree.getJsonModelDescriptor()`) und das Mapping darüber robuster gemacht wird (statt reinem Name-Match).

## 6. UI

- Dritte Checkbox **„Model“** im Tree-Header neben link/diff (`JackEditTree.java:82-105`), über den bestehenden `syncingToggles`-Mechanismus an beide Trees gekoppelt.
- Banner wie in §4. Statuslabel wiederverwenden (`dependenciesStatusLabel`-Pattern) für „keine Description“ / „kein Typ/Feld“.
- Modus-Anzeige im rechten Pane-Header analog `TreeDiffSides`-Badge.

## 7. Phase 2: inverses Highlighting — **umgesetzt** (inkl. Overlay-**Linienbündel**: jede Instanz links → Deklaration rechts)

Selektion **rechts** auf einem Typ-/Feld-Node im Model-Tree → alle Instanzen **links** mit diesem Typ/Feld werden selektiert (Multi-Selektion, `DISCONTIGUOUS_TREE_SELECTION`) und der erste Treffer wird in den Viewport gescrollt. Umsetzung: `ModelViewController.instancesOf(declName)` traversiert den left `EditTree` und sammelt Objekte mit `getJsonType().getTypeName() == name` sowie Properties mit `getJsonField().getFieldName() == name`; `syncRightNow()` setzt die Selektion unter dem `syncingSelection`-Guard (kein Feedback-Loop zum links→rechts-Sync). Kein Treffer → die linke Selektion bleibt stehen. **Linienbündel:** Alle Treffer landen in `currentLefts`, `modelLinePairs(host)` liefert je Instanz ein Rechteck-Paar (gemessene Label-Boxen via `labelBoundsOf`, Cap 100); das Overlay zeichnet im MODEL-Modus für jedes Paar eine Linie via `drawLink` — rechts Selektion = ein Bündel von der Deklaration zu allen Instanzen, links Selektion = einzelne Linie (`currentLefts` = einelementig).

## 8. Implementierungsschritte (Vorschlag, Branch `feature/modelview`)

1. ~~`PaneMode`-Enum + Modus-Logik~~ **erledigt** (`PaneMode`, `modelOpen`/`showModelPane()`/`closeModelView(lastMode)`, Model-Checkbox in `JackEditTree`).
2. ~~Neue Klasse `ui/ModelViewController.java`~~ **erledigt** (`activate()/deactivate()/flush()/syncNow()`, Debounce, Cache via `setModelCache`, Banner-Label).
3. ~~Model-Tree-Laden + Cache~~ **erledigt** (`openModel(File)` mit mtime/size-Cache; shared Cache: `WoodWindow.modelCache`, verdrahtet in `BundleSessionController.wireDependenciesController`; read-only rightTree; Banner + Close → `lastMode`; DIFF↔MODEL-Ausschluss).
4. ~~Mapping Selektion links → rechts~~ **erledigt** (`declarationOf(node)`: Typ via `getJsonType().getTypeName()`, Feld via `getJsonField().getFieldName()` bevorzugt unter dem Parent-Typ; `selectInRight` + Scroll; `syncingSelection`-Guard).
5. ~~Tests + Doku~~ **erledigt** (`ModelViewModeNGTest` 3/3, `ModelViewControllerNGTest` 5/5, in `wjj_testng.xml`).

## 9. Tests

`ModelViewControllerNGTest` (analog `DependenciesPaneControllerNGTest`, 5/5, eingetragen in `test_assets/wjj_testng.xml`):

1. Objekt-Klick (mit `jsonType`) selektiert Typ-Deklaration rechts (Name-Match), inkl. Scroll.
2. Property-Klick (mit `jsonField`) selektiert Feld-Deklaration unter dem Parent-Typ rechts.
3. Knoten ohne Typ/Feld → Statuslabel, rechte Selektion unverändert.
4. Kein Descriptor geladen → MODEL nicht verfügbar / Status „keine Description“.
5. Moduswechsel DEPENDENCIES ↔ MODEL ↔ DIFF: nur ein Overlay aktiv; nach MODEL close → lastMode; Diff-Kontext überlebt MODEL (rediff nach MODEL-Rückkehr).

Plus Cache-Test: gleiche Description zweimal öffnen → kein Rebuild; mtime-Änderung → Reload.

## 10. Offene Punkte

- Name-Match vs. Descriptor-Match im Model-Tree (v1: Name; später evtl. über `modelTree.getJsonModelDescriptor()`).
- MODEL ohne Descriptor am left tree (z. B. bundle-weite Description) — v1: nur wenn `getJsonModelDescriptor() != null`.
- Soll MODEL im Bundle-Kontext die Description des aktiven Bundle-Ressource nutzen (Provider-Synonym)? — Klärung in der Implementierung.
