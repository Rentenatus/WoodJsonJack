# CONCEPT_Harness — WoodHarness: Orchestrierung kleiner lokaler Modelle (Ollama)

**Produktname:** **WoodHarness** — die Harness-Ebene ist eigenes Produkt/Projekt zwischen
jsonCasted_edit und WoodJsonJack (Architektur: `jsonCasted → jsonCasted_edit → WoodHarness → WoodJsonJack`).
**Status:** Konzept beschlossen, implementiert und gemergt auf `develop` (Branch `feature/harness-impl` ist in develop/main aufgegangen)
(WoodHarness-Quellen in `src_jh/`, Package `de.jare.harness`: Engine, Modell + Codecs, Prompts, Metriken,
Tooling, RAG, Skills, Mindset, Lineage/Evolution, Feedback-Loop, Provider ollama+hosted, SPI `spi/`;
Swing-View liegt host-seitig im WJJ unter `de.jare.tree.ui.harness`; wjj-Suite 309/309 grün —
Fortschritt siehe `docs/working/PROGRESS_Harness.md`)
**Autor:** Konzept aus der Session-Diskussion
**Geltungsbereich:** WoodHarness (Produkt, Quellen in `src_jh/`), Package `de.jare.harness`; host-agnostisch
(WJJ/Swing heute, TUI später) über die SPI `de.jare.harness.spi`

---

## 1. Motivation und Ausgangsproblem

Ziel: Ein kleiner „Harness" (Arbeitsgeschirr) im Editor, der Aufgaben strukturiert abarbeitet und dabei
**lokale Ollama-Modelle** nutzt. Diese Modelle sind etwa 10 % (oder weniger) so stark wie die gehosteten
Mistral-Modelle. Das zentrale Problem: **Kleine Modelle vergessen ihre Anweisungen**, sobald der Kontext
lang wird. Daraus folgt die Kernentscheidung:

> **Die KI orchestriert nie.** Der Ablauf ist deterministischer Java-Code. Das Modell beantwortet pro
> Aufruf genau **eine** gekapselte Frage und gibt **strukturiertes JSON** zurück. Der Zustand lebt nie im
> Prompt, sondern immer im Task-Baum.

## 2. Kalkulatoren: ein Interface, zwölf Zwecke

Alle Kalkulatoren implementieren **ein globales Interface** (kein pro Zweck — der Treiber behandelt alle
gleich, `CalcResult` serialisiert polymorph über `kind()`):

```java
interface HarnessCalculator {
    Kind kind();                        // Zweck als Diskriminator
    CalcResult calculate(CalcContext ctx);
}
```

**`Kind` ist kein geschlossenes Enum, sondern eine Registry-Klasse:** Die eingebauten Zwecke
sind `public static final Kind`-Konstanten (quellkompatibel), zusätzliche Literale deklariert der
User im Root des Modells als **`kinddefs[]`** und nutzt sie in `quests[]`/`loops[]` ohne zu
kompilieren. Der Codec validiert jedes Kind-Literal gegen „built-ins ∪ kinddefs[]" — Tippfehler
failen weiterhin mit klarer Meldung. Custom-Kinds ohne eingebautes impl bekommen den generischen
deterministischen Fallback (`decision "done"`).

| Kind | Aufgabe |
|---|---|
| `RELEVANCE` | Legt die Prompt-Liste für einen Aufruf fest (siehe §4) |
| `SPLIT` | Ist der Task aufspaltbar? Ja → Subtasks anlegen, Task zur Zusammenfassungsaufgabe umschreiben |
| `COMPLETE` | Nur Vollständigkeit des AUFTRAGS (User-Prompt: „Ist unsere Frage komplett?“), sonst nichts — nie die Antwort (das ist EVALUATE). Der Score ist **kein Stop-Kriterium**: Gestoppt wird ausschließlich über CHECK |
| `WORK` | Führt den Task aus — deterministisch (Tool-Calls) **oder** Ollama-Aufruf |
| `EVALUATE` | Bewertet das Ergebnis, setzt Status + Score (0–100) am Task |
| `CHECK` | Je Status: doch Subtasks nötig? Oder Retry mit verbesserter Aufgabenstellung (Prompt-Supplement am Task) |
| `ABORT` | Endlos-Schutz: max. Iterationen/Tiefe/Retries, Score-Stagnation, Token-Budget — läuft bei jedem Loop mit |
| `SUMMARIZE` | Fühlt Kinder-Ergebnisse zur Eltern-Antwort zusammen (Eltern-Score = deterministische Aggregation, LLM scored nur Blätter) |
| `CLOSE` | Finalisiert den Task, rollt Status nach oben, schreibt Artefakt |
| `RAG_STORE` | Chunk in die Projekt-RAG schreiben (nur bei EVALUATE ≥ Schwelle) — Details §11 |
| `RAG_RETRIEVE` | Relevante Chunks suchen → DATA-Segment der Prompt-Liste — Details §11 |
| `RAG_PRUNE` | Veraltete RAG-Chunks entfernen (Dedup, Supersede, Score, Budget) — Details §11 |

**Modell-Binding pro Kalkulator:** Jedes Kalkulator-Exemplar bindet über **`modelclass`** (z. B.
`"work": {"impl":"ai","modelclass":"edit"}`, `"abort": {"impl":"deterministic"}`) — der Wert ist der
**purpose** (z. B. `"edit"`), nicht der Modellname; die Auflösung `purpose → [{provider, model, size,
costFactor, toolCapable}]` steht nur in der Top-Level-Liste `modelclasses[]` des Modells (§5), nie im
Slot. Mehrere Modelclasses können denselben purpose tragen — bei Mehrfachbelegung wählt der Kalkulator
anhand von `size` (B, ganzzahlig).
Provider `ollama` defaultet auf `http://localhost:11434`.
**Sonderzweck `scoring`:** sehr kleines Modell (z. B. `phi4-mini`, size 4) für schnelle Einschätzungen
ohne Tooling — ob ein Thema ins Fachgebiet X fällt, welche Aufgabenart Y, Score auf Skala 0..1 oder
nur die Anzahl der Tasks in einem Prompt. Billig und schnell, daher eigener purpose.
**Deterministische Implementierung bleibt immer als Fallback** erhalten — auch für AI-Kalkulatoren bei
JSON-Schema-Verstoß (Parse-Fail → Fallback, Event im Log).
**Provider & Nebenläufigkeit:** `provider` in der Modelclass ist `ollama` (lokal), **`hosted`**
(z. B. Mistral-API) **oder `system`** — der Pseudo-Provider für den eingebauten Determinismus:
ein Slot mit `impl: "ai"` auf einer `system`-Modelclass ruft keinen Provider auf, die Fabrik
liefert den deterministischen Kalkulator des Kind (dasselbe Verhalten wie der Catch-Mapping-
Fallback); bei `purpose: "rag"` ist `system` das deklarierte Hash-Embedding (`model` =
Store-Schlüssel, z. B. `hash-embedding`). Vergleich case-insensitiv (`Modelclass.isSystem()`).
Nebenläufigkeit ist denkbar, **aber nicht innerhalb von Ollama** (ein lokales Modell
wird sequenziell bedient); erlaubt ist aber, **mehrere Modelle für dieselbe Quest parallel** zu fahren —
z. B. ein Ollama- und ein gehostetes Modell als zwei Kandidaten derselben Aufgabe (Evolutions-Kandidaten
können lokale und gehostete Provider mischen).
**Provider-Ausfall:** Ein ausgefallener Provider wird **gemerkt und markiert** (`available: false` +
Zeitstempel der letzten Störung an der Modelclass / in den Metriken); betroffene Calls fallen auf den
deterministischen Fallback oder einen anderen Provider zurück. **Kostenlimits in Euro sind nicht vorgesehen.**

## 3. Task-Baum als persistierte Projektion (Trace) des Laufs

**Prompt-Regel (entschieden, §10.13): Prompts stehen AUSSCHLIESSLICH als Params in der Konfig-JSON**
(`assets/harness/harness-model.json` bzw. `<projekt>/.wood/harness-model.json`) — nie als
Code-Default in Kalkulatoren. Fehlt `systemPrompt`, ist das ein PARAMETER-Fehler (PARAM_ERROR-Metrik),
kein versteckter hartkodierter Prompt. `HarnessService.defaultModel()` lädt deshalb das gebundelte
Asset (fehlende Kinds werden deterministisch ohne Prompts ergänzt).

Die Daten des Harness-Fensters werden **als Baum gespeichert** und via jsonCasted persistiert
(`<projekt>/.wood/harness.json`, §5). Jeder Task-Knoten: `id, taskType, title, status, score, children, calculatorLog[]`.
Das Harness-Fenster zeigt den Baum live (Status-Farben, Score-Badges); Klick auf einen Knoten zeigt dessen
Kalkulator-Protokoll. Pro Aufruf wird im Knoten ein Log-Eintrag angehängt: `kind, attempt, segmentRefs[], promptHash, result`.
**Wichtig:** Dieser Baum ist nicht die Source of Truth des Laufs, sondern deren Projektion — die
Runtime-Wahrheit liegt im memory-Package (§3 unten, §10).

**Baumstruktur = plain POJO (entschieden, revidiert — die frühere EditTree-Kopplung wurde entfernt,
siehe PROGRESS_Harness.md §10.11):** `TaskData` ist ein **einfaches Datenobjekt** (id/taskType/title/status/
score/attempt/… + `children[]` + `calculatorLog[]` + `calls[]`) — **JSON ist direkt seine Persistenzform**
(`TaskData.toJson/fromJson`, der Codec baut nichts per Hand). Kein EditNode, keine Registry, kein
Zwei-Welten-Problem; src_jh hängt dafür nicht mehr von jsonCasted_edit ab. Die UI baut ihren JTree direkt
aus den TaskData-Objekten. Pro Kalkulator-Aufruf wird ein **`CalcCall`** an `calls[]` angehängt
(input-Prompts, CalcResult-Payload, LoopAction mit type/flow/detail) — das ist die **sichtbare
Datenbewegung** des Laufs im Baum. **Mutationen laufen nicht direkt, sondern als Commands über eine
Command-History — entschieden in §18.**

**Zwei Schichten — Runtime-Wahrheit vs. persistierte Projektion (entschieden):** Die Logik des Laufs
lebt **unabhängig** in der Runtime-Schicht — dem Package `de.jare.harness.memory` (`MemoryQuest` mit
`WorkOrder`/`WorkCache`/`WorkResponse`) und der `HarnessInstance` (Call-Log, Metriken, Call-Stack des
Engines). `TaskData`/EditTree ist **nur die Projektion** dieses Laufzeit-Zustands in den Baum: die Struktur
(parent/children), eine **überschreibbare „aktuell"-Zelle** (`status`, `score`, `attempt` — wie ein
Fortschrittsbalken, der sich bei jedem Schritt neu malt) und der **append-only Call-Log** (`calculatorLog[]`,
die Historie der Kalkulator-Aufrufe — nie überschrieben, sie ist das Gedächtnis für HISTORY-Segments und
Feedback-Loop). Der Engine schreibt seine Ergebnisse in die Runtime (`instance.logCall`, WorkOrder-Status);
ein schmaler Bridge-Pfad (die write-through-Setter der TaskData-Facade) projiziert sie in die EditTree und
feuert die Change-Events, über die Host-View und Codec laufen. TaskData ist damit der **Trace** des Laufs,
nicht sein State — die Wahrheit liegt im memory-Package, die Projektion im Baum.
**Result-Channel zwischen Kalkulatoren:** Ergebnisse werden nicht über den Baum, sondern über den
**WorkCache** (Runtime-Wahrheit) durchgereicht — der Engine legt jedes atomare `CalcResult` nach dem
Aufruf unter dem Kalkulator-Namen und als `lastResult` in `ctx.workCache()` ab; ein Folge-Kalkulator
derselben Puzzle-Sequenz liest das Vorgänger-Ergebnis von dort (z. B. liest `askai.decompose` das
`questCount` aus dem Payload von `scoring.countQuests`, um N Subprompts/Subtasks zu erzeugen).
Die Swing-Seite kopiert nichts: `JackTreeModel` hängt die EditNode-Instanzen
direkt als `userObject` in die `DefaultMutableTreeNode` — Harness und JTree zeigen **dieselben Instanzen**.
Sync: Der Harness mutiert die EditTree und feuert die bestehenden Events (`TypeParserListener` /
`notifyChildAdded/Removed/…`); der Host (WJJ) hängt sich als Listener ein und stößt
`rebuildFromDomain()`/`structureChanged` an (EDT-Marshalling via `SwingUtilities.invokeLater`, da der
Harness nicht auf dem EDT läuft). **Schutz vor Fremdeinwirkung:** Harness-Bäume sind read-only für die UI —
entweder `readOnly`-Flag an der EditTree, das jede `CommandAvailability` verweigert, oder das Harness-Panel
führt keine Edit-Commands aus; einziger Mutationspfad ist die TaskData-Facade. Das Read-only schützt auch
den Node-Lebenszyklus (kein deepCopy/Undo/Cut auf Harness-Bäumen, sonst zeigt die Back-Reference ins Leere).
Verworfene Alternativen:
TaskNode-extends-EditNode (sealed interface, 4 permits), ViewNode als 5. permit (src_jh dürfte ihn nicht
benutzen), ViewNode in jsonCasted als eigener Baum (Editor müsste konvertieren), TaskData als reine
JsonNode-Facade ohne Back-Reference (zwei Mutationspfade), TaskData als Instanz in den Attributes
(nicht serialisierbar, Persistierung bräuchte Sonder-Codec).

Pipeline pro Task (deterministischer Treiber): CHECK → COMPLETE/SPLIT → WORK → EVALUATE → CHECK
(Retry mit Prompt-Supplement | Subtasks) → SUMMARIZE → CLOSE. ABORT wird in jedem Durchlauf konsultiert.

**Entry Points (beides):** (1) **Tool-Aufruf** — direkt aus dem Prompt-Fenster; (2) **Selektion im Editor**
— nur indirekt: Aus der Selektion wird ein Prompt konstruiert und im Prompt-Fenster fortgesetzt.

## 4. Prompt-Trennung: Liste statt Einzelprompt, streng reglementiert

Ein einzelner Prompt reicht nicht — jeder Aufruf bekommt eine **geordnete Liste von Segmenten**:

```java
record PromptSegment(Category cat, String ref, String text, int maxTokens) {}
enum Category { SYSTEM, SKILL, HISTORY, DATA, AUFTRAG }   // Reihenfolge fix
```

Regeln (vom Treiber hart durchgesetzt, nicht verhandelbar):

- Reihenfolge fix: SYSTEM → SKILL → HISTORY → DATA → AUFTRAG.
- Budgets pro Kategorie und gesamt (z. B. max. 2 SYSTEM, 1 SKILL, 3 HISTORY, 2 DATA, 1 AUFTRAG; harte Token-Deckel). Wer sprengt, fliegt deterministisch raus.
- Quelle pro Segment: `ref` (dateibasiert, versioniert, z. B. `prompts/system/orchestrator.v3.md`) oder inline (nur für generierte Inhalte).
- **Anti-Vergessen-Mechanismus:** HISTORY ist nie Roh-Historie, sondern vorkondensierte Zusammenfassungen aus dem `calculatorLog` des Tasks (max. 3 Segmente — **gemeinsames Budget**, reserviert für die beiden Produzenten: SUMMARIZE der Vorrunde und die `compact`-Methode bei `ANSWER_VERBOSE`, §13; sie konkurrieren um dieselben 3 Segmente). Dazu ein kurzer **Sticky-Facts**-Block (max. ~150 Tokens: Projektpfad, Sprache, Schema) in jedem Prompt.
- Innerhalb eines Laufs zustandslos, aber mit Konversations-Einstieg: Jede `execute()`/Loop-Iteration
  startet mit genau einem AUFTRAG-Segment (`conversation`), das vier gelabelte Zeilen trägt —
  `AUFTRAG:` (Task-Prompt), `ANTWORT:` (Blatt-Antworten), `BEWERTUNG:` (EVALUATE-Ergebnisse),
  `ZUSATZ:` (promptSupplement) — leer, solange noch nichts da ist (`PromptFormatter.conversationLines`).
  Über Aufrufe/Runs hinweg bleibt jeder Call zustandslos — Langzeitgedächtnis läuft nur über
  ProjectMemory (§17).

Der **RelevanceCalculator** (`kind() == RELEVANCE`) Adressiert die Liste über **Task-Typ × Bearbeitungs-Schleife (attempt) × Modell-Version**:
`relevance(taskType, attempt, kind, modelVersion) → [segmente]`. Default-Implementierung **deterministisch**
(Registry/Tabelle im Repo — billig, reproduzierbar, versionierbar); Ollama-Implementierung optional, deren
Vorschlag der Treiber gegen Budgets + erlaubte Refs validiert und hart beschneidet.

## 5. Zwei Ebenen: Harness-Modell (Blaupause) vs. Harness-Instanz (Lauf)

- **Harness-Modell** = deklarative Blaupause: Quests mit Kind + Slots (ein Calculator je Slot, mit
  `mutation`-Label), Prompt-Kategorien + Budgets, Task-Typen, Loop-Regeln, Modell-Bindings,
  Abbruch-Grenzen, Evolutions-Punkte (`evolvable: true` an der Quest).
  Die Modell-Datei (`harness-model.json`) ist eine **JsonItemDefinition-beschriebene JSON** — parsebar,
  validierbar, im WJJ-Tree editierbar wie jedes Bundle.
- **Harness-Instanz** = das laufende Ding: Task-Baum + Aufruflog + Statistiken, verweist per Pfad auf genau
  eine Modell-Version. Die Instanz-Datei lebt **lokal im Projekt unter `<projekt>/.wood/harness.json`**
  (lokale Mutationen + lokale Verwendung); der **trainierte Master** liegt analog im Benutzerverzeichnis
  (`~/.wood/harness/`, siehe Lessons §8). „Instanz + Modell-Verweis" ist damit eine stinknormale
  WJJ-Modellierung.
- **Kein explizites Registrieren** des Harness in `.wood/project.json` — die Eindeutigkeit garantieren
  die `.wood/`-Pfade selbst (`harness.json`, `harness/`, `rag/`, `skills/`).
- **Persistierung atomar:** alle Harness-Dateien (`harness.json`, `lineage.json`, globale
  `metrics.json`, RAG) werden per **write-temp-rename** geschrieben (tempäre Datei + atomares Umbenennen).

### Modellstruktur: Beispiel-JSON und Baumansicht

```json
{
  "name": "default-harness",
  "version": "1.0.0",
  "taskTypes": ["RESEARCH", "CODE_EDIT", "TEST_RUN", "SUMMARIZE"],
  "promptBudgets": { "SYSTEM": 2, "SKILL": 1, "HISTORY": 3, "DATA": 2, "AUFTRAG": 1, "maxTokensTotal": 4000 },
  "abortLimits": { "maxIterations": 50, "maxDepth": 5, "maxRetries": 3, "maxToolCalls": 10 },  // finale Defaults, entschieden in §15
  "modelclasses": [
    { "provider": "ollama", "model": "qwen3.8:27b",  "purpose": "investigation", "size": 27, "costFactor": 1.0, "toolCapable": true },
    { "provider": "ollama", "model": "devstral-small-2:24b", "purpose": "edit",   "size": 24, "costFactor": 2.0, "toolCapable": true },
    { "provider": "ollama", "model": "glm-4.7-flash:latest", "purpose": "plan",   "size": 30, "costFactor": 1.0, "toolCapable": true },
    { "provider": "ollama", "model": "granite3.3:8b", "purpose": "evaluation",     "size": 8,  "costFactor": 0.5, "toolCapable": false },
    { "provider": "ollama", "model": "manutic/nomic-embed-code:latest", "purpose": "rag", "size": 0, "costFactor": 0.2, "toolCapable": false }
  ],
  "quests": [
    {
      "kind": "WORK",
      "evolvable": true,
      "slots": [
        { "id": "work.base", "mutation": null,
          "calculator": { "type": "atomic", "impl": "ai", "modelclass": "edit" } },
        { "id": "work.m1", "mutation": "Mutation-Resolve-01",
          "calculator": { "type": "puzzle", "strategy": "sequence",
            "children": [
              { "type": "atomic", "impl": "ai", "modelclass": "investigation" },
              { "type": "atomic", "impl": "deterministic", "tool": "fs.read" }
            ] } },
        { "id": "work.m2", "mutation": "Mutation-Resolve-02",
          "calculator": { "type": "atomic", "impl": "ai", "modelclass": "plan" } },
        { "id": "work.m3", "mutation": "Mutation-Resolve-03",
          "calculator": { "type": "atomic", "impl": "deterministic" } }
      ]
    },
    {
      "kind": "ABORT",
      "slots": [
        { "id": "abort", "mutation": null,
          "calculator": { "type": "atomic", "impl": "deterministic" } }
      ]
    }
  ],
  "loops": [
    { "id": "main", "items": [
      { "id": "abort", "kind": "ABORT",     "trigger": "START"   },
      { "id": "split", "kind": "SPLIT",     "trigger": "EXECUTE" },
      { "id": "work",  "kind": "WORK",      "trigger": "EXECUTE" },
      { "id": "eval",  "kind": "EVALUATE",  "trigger": "EXECUTE" },
      { "id": "rag",   "kind": "RAG_STORE", "trigger": "EXECUTE" },
      { "id": "check", "kind": "CHECK",     "trigger": "EXECUTE" },
      { "id": "sum",   "kind": "SUMMARIZE", "trigger": "EXECUTE" },
      { "id": "err",   "kind": "ABORT",     "trigger": "CATCH"   },
      { "id": "close", "kind": "CLOSE",     "trigger": "CLOSE"   }
    ] }
  ]
}
```

```
HarnessModel  (harness-model.json, JsonItemDefinition)
├── taskTypes[], promptBudgets{}, abortLimits{}
├── modelclasses[]   ← **Liste** (kein JsonMap-Key mehr): value = { provider, model, purpose, size, costFactor, toolCapable }
│     `purpose` ist die Rolle (z. B. "investigation") und **nicht eindeutig** — mehrere Modelclasses
│     dürfen denselben Zweck tragen; Slots adressieren den Zweck, Kalkulatoren wählen bei Mehrfach-
│     belegung über `size` (Parameter in B, ganzzahlig, 0 = unbekannt; aus "27b" im Namen parsebar).
│     Modellnamen nur hier, nie in Slots; inkl. purpose "rag" für die Projekt-RAG, §11
├── quests[]
│   └── Quest  (kind, evolvable)
│       └── slots[]
│           └── Slot  (id, mutation — default null/unbelegt; benennt die Evolutions-Variante)
│               └── calculator: HarnessCalculator
│                   ├── "atomic"  → impl: deterministic | ai (+ modelclass: <klasse aus modelclasses>)
│                   └── "puzzle"  → HarnessCalculatorPuzzle
│                       └── children: HarnessCalculator[]   ← rekursiv: jeder Eintrag wieder atomar ODER Puzzle
└── loops[]          ← benannte Loops (id eindeutig); "main" ist der Einstieg des Laufs.
    └── Loop  (id)   fehlte `loops[]`, gilt die Legacy-Reihenfolge als default "main" (§15.6)
        └── items[]  ← LoopItem: { id, kind, loop? (SubLoop-Ref), trigger: START|EXECUTE|CATCH|CLOSE (default EXECUTE) }
```

**Rekursionsregel (binding):** Das Element `HarnessCalculator` ist entweder **atomar** (`impl` + optional
`modelclass`/`tool`) oder ein **`HarnessCalculatorPuzzle`**, das eine Liste von `HarnessCalculator` trägt —
diese können selbst wieder komponiert (Puzzle) oder atomar sein. Der Treiber liest den Baum rekursiv;
Blätter sind die eigentlichen Aufrufe, Puzzle-Knoten nur Orchestrierung (z. B. `strategy: sequence`).
**Quest/Slot-Regel (binding):** `kind` und `evolvable` sitzen an der **Quest**, nicht am Slot; der Slot
trägt nur `id`, `mutation` (default unbelegt) und den `calculator`. Die drei `Mutation-Resolve-*`-Slots
im Beispiel sind die drei parallelen Kandidaten eines Evolutions-Schritts (§7) an einer `evolvable` Quest.
Damit ist §13 (Composite Calculators) im Modell selbst abbildbar: ein Slot kann einen ganzen
Kalkulator-Teilbaum tragen.

**Loop-Regel (binding, Details in §15.6 und `docs/working/DESIGN_Loops.md`):** `loops[]` definiert
benannte Abläufe. Ein **LoopItem** trägt feste Attribute: `id` (Log-/Debug-Label), `kind` (Quest-Kind,
dessen Slots ausgeführt werden), optional `loop` (Ref auf einen anderen Loop — SubLoop-Aufruf statt
Quest-Ausführung) und `trigger` (`START` einmalig beim Loop-Eintritt, `EXECUTE` pro Iteration in
Listenreihenfolge, `CATCH` bei fachlichem Fehler, `CLOSE` einmalig beim Verlassen im finally;
default `EXECUTE`). Zwei Namensräume bleiben sauber getrennt: `quests[]` definiert pro **Kind** das
„Was“ (Slots), `loops[]` das „Wann/In welcher Reihenfolge“ (Lifecycle). Alle fachlichen
Entscheidungen (Guards, Schwellen, Steueraktionen) bleiben in den Kalkulatoren bzw. deren
Slot-Params — der Loop führt nur nach Vorschrift aus und wertet die **LoopAction** des jeweiligen
Kalkulators aus.

## 6. Aufruflog: Kennzahlen statt Texte

Pro Kalkulator-Aufruf landet nur das strukturierte Kennzahlen-Set im Log — **nie die Prompt-Texte**
(die bleiben als Hash + Segment-IDs referenzierbar):

```
{ aufrufId, taskId, taskType, kind, slotId, modelVersion, attempt,
  dauerMs, tokensIn, tokensOut, score, status, decision,
  loopId, loopItemId, trigger,         // Loop-Kontext des feuernden Items (§15.6) — null außerhalb konfigurierter Loops
  paramError,                          // offending param key bei PARAMETER-Fehlern, sonst null
  parent1: {aufrufId, score, status},  // redundant (schnelle Aggregation ohne Join)
  parent2: aufrufId                    // Link genügt: parent3+ sind über den parent2-Eintrag
                                       // (dessen redundantes parent1) per Walk beliebig tief erreichbar
}
```

**Loop-Struktur und Parameterfehler werden mitgemessen (§6):** Jeder Call wird zusätzlich unter dem
Key `loop:<loopId>/<itemId>@<trigger>` aggregiert — Loops sind damit genauso bewertbar wie Slots.
`PARAMETER`-Fehler (unbekannter/invalider Config-Param, z. B. `temperature` nicht parsebar; strikte
Builder via `CalculatorBuilder.rejectUnknown`) landen in der neuen Kategorie `PARAM_ERROR`, gekeyed
pro Slot **und** pro Param (`slotId@paramKey`). **Mutation erbt anteilig:** `cloneWithInheritance`
trägt die alte EMA als Prior mit (Count × priorWeight) statt hart zu resetten; `cloneWithReset` bleibt
als priorWeight=0 erhalten. Die Struktur-Bewertung ist eine berechnete Sicht:
`structureScore = ema(SCORE) − 100·(wFail·ema(FAIL_RATE) + wParam·ema(PARAM_ERROR))`.

parent3 und tiefer werden **nicht** gespeichert — die Information liegt über die Kette bereits vor.

**ID-Vergabe:** `taskId`/`aufrufId` kommen aus einem **internen Zähler im WJJ**, persistiert als
`nextId` in `<projekt>/.wood/harness.json`. Nach einem WJJ-Restart wird der **persistierte Counter geladen**
(nicht per Scan die Max-ID gesucht — Log/Archiv kann gekürzt sein); defensiv gilt
`nextId = max(persistierter nextId, höchste gefundene ID in Baum + Log)`.

Statistiken kummulieren pro Slot über die Instanz: Ø-Score, Ø-Tokens, Ø-Dauer, Status-Anteile, gruppiert nach Task-Typ × Kind.
Der Roh-Log bleibt lokal; **global** landet nur die aggregierte Kennzahlenliste (M × 3, mit Fade) — siehe §8.

## 7. Der Harness lebt: Swap, Evolution, Stammbaum

1. **Swap nur zwischen Läufen (nie mitten im Lauf):** Laufende Tasks rechnen die alte Version zu Ende.
   Es gibt eine **Feedback-Schleife nach dem Lauf** (nach CLOSE des Root-Tasks): Erst wenn die Statistik
   bestimmte Schwellen überschreitet (z. B. Ø-Score < 50 über die letzten N Aufrufe bei gleichem Task-Typ),
   wird ein Swap vorgeschlagen und als **Kind-Version im Stammbaum** erzeugt — wirksam ab dem nächsten Lauf
   (das alte Modell wird dann entladen). Während des Laufs bleibt die Modell-Version frozen.
2. **Evolutions-Schritt:** An als `evolvable` markierten Task-Punkten dürfen kurzfristig **3 alternative Implementierungen** desselben Slots parallel laufen. Nach einem Messfenster (z. B. 20 Aufrufe) werden zwei verworfen, sobald eine Alternative die Zuverlässigkeitsschwelle signifikant schlägt (z. B. Ø-Score +15 und FAIL-Rate halbiert). Verlierer landen mit ihren Stats ins Archiv.
   **Selection-Regel (umgesetzt, §10.13):** (a) harte Gates zuerst — ein Kandidat gewinnt nur, wenn er base um `SCORE_DELTA` schlägt UND die FAIL-Rate auf höchstens `FAIL_RATE_FACTOR`·base drückt; (b) unter den Gate-Passern rangiert die **`structureScore`** (`ema(SCORE) − 100·(wFail·ema(FAIL_RATE) + wParam·ema(PARAM_ERROR))`), nicht der rohe Ø-Score — Parameterfehler werden so bestraft; (c) bei dünnem Messfenster (< `MIN_SAMPLES` = 3) ist die structureScore eines frischen Knotens 0-Rauschen, dann rangiert der rohe Ø-Score.
   **Herkunft der 3 Kandidaten — alles drei, gewichtet:**
   - **Hauptquelle: feste Kandidatenliste** (im Modell/Repo versioniert) — am meisten Kandidaten.
   - **Selten: zwei zufällige Mutationen** — fallen sie schlechter aus, verfallen sie einfach (ins Archiv).
   - **Per Ollama vorgeschlagen** (z. B. 3. Vorschlag: `{in-prompt learning | guardrails | in drei Aufrufe je Kategorie splitten}`) — höhere Komplexität, braucht eine eigene Logik-Welt; optional, nie ohne Validierung durch den Treiber.
   - **Konkretes Beispiel (manuell vorgemacht, läuft künftig automatisch als Evolution):** Mutation des
     Slot-Params `systemPrompt` von `scoring.countQuests` (phi4-mini, 3.8B). Baseline-Prompt („count how
     many distinct quests…“) lieferte auf dem Benchmark-Prompt „wie viel ist 2*4 und wie viel 7*8 ?“ nur
     7/12 korrekt (der Joined-Clause wurde als 1 gezählt). Mutations-Kandidat: regelbasierter Prompt ohne
     Few-Shot-Beispiele (jede fragende/auffordernde Klausel = 1 Quest, auch mit „und“ verbunden; Grüße = 0;
     striktes JSON) — 12/12 auf dem Benchmark, 8/8 auf jedem Kontrollfall (1er, 2er-de, Greeting+Task), da
     kleine Modelle Few-Shot-Beispiele eher reproduzieren als den Userprompt analysieren. Gemessen im
     Messfenster gegen einen Holdout-Prompt-Set, Gewinner wird als Kind-Version in die Lineage übernommen
     (Commit `d846a30`). Dieselbe Messung (Mutationen eines Slot-Params gegeneinander scoren) ist genau das,
     was der Evolutions-Schritt im laufenden Betrieb automatisiert.
3. **Stammbaum:** Jede Modell-Änderung (Swap, Evolution, manuelles Editieren) erzeugt eine neue Modell-Version mit Parent-Verweis — persistiert projekt-lokal in `<projekt>/.wood/harness/lineage.json` (versionId, parentId, created, changeDescription, statsSnapshot, slots). Rollback = Instanz auf ältere Version zeigen; Weiterschreiben = Kind-Version vom aktuellen Stand.
4. **Parameterfehler als Mutations-Maß (§6):** Häufige `PARAM_ERROR` (Kategorie im MetricsStore, gekeyed pro
   Slot **und** pro Param `slotId@paramKey`, dazu unter `loop:…`-Keys für die Loop-Struktur) sind ein
   eigenes Schwellen-Kriterium der Feedback-Schleife: Überschreitet die PARAM_ERROR-Rate eines Slots/Loop-Items
   im Messfenster eine Schwelle, ist das ein starker Hinweis auf falsche oder zu komplexe Parametrisierung —
   der betroffene Slot (bzw. das Loop-Item) wird zum **Mutations-Kandidaten** (Punkt 2), z. B. Param fixen
   oder Prompt/Guardrails mutieren. Die `structureScore` (§6) fasst SCORE, FAIL_RATE und PARAM_ERROR zu einer
   Struktur-Bewertung zusammen, die Evolution und Swap gleichermaßen speist.

## 8. Kopplung lokal ↔ global: aggregierte Kennzahlen, nie Harnesses, keine Event-Sammlung

Kein Harness-Merge nötig — Kopplungseinheit ist die **aggregierte Kennzahl**, nicht das Event. Der globale
Store sammelt **keine Einträge** (kein append-only Log, keine nachträgliche Generations-Filterung):

- Global liegt `~/.wood/harness/metrics.json`: pro Harness-Knoten (Signatur = Modell-Version + Slot-Signatur
  + projectIdHash) **genau eine vererbbare Kennzahlenliste der Größe M × 3** — M Metrik-Kategorien
  (z. B. score, tokensOut, dauerMs, failRate, retryCount), je an **3 Tiefen** der Aufruf-Kette
  (parent1/2/3 aus §6). Pro Bucket genau eine Metrikaussage.
- **Update-Regel pro lokalem Aufruf:** count += 1, sum/max/min akkumulieren, und **Fade**:
  `ema = 0.9 * ema_alt + 0.1 * wert_neu`. Es wird nur aufaddiert/maximiert/minimiert/gefded — nie gespeichert,
  welche Generation den Wert produzierte.
- **Lokale Sicht** = die Kennzahlenliste des eigenen Knotens (konsistent zur lokalen Lineage);
  **globale Sicht** = Aggregation über alle Knoten. Kein Abgleich, kein Konflikt.
- Global → lokal fließt nur lesend: **Priors** (Ø-Score, EMA etc. aus der globalen Liste) speisen
  Zuverlässigkeitsschwelle und Kandidatenwahl der 3 Evolutions-Alternativen. Entscheidungen bleiben lokal.
- **Vererbung beim Klonen (Evolution):** Das Kind übernimmt die Kennzahlenliste des Eltern-Knotens komplett,
  setzt aber die Buckets der **mutierten Quest/Slot-Stellen** zurück (unmeasured) — Baseline bleibt die
  ungemutete Historie.
- **Lessons Learned** wandern kontrolliert global: bei signifikantem Vorsprung über das globale Prior wird
  die siegreiche **Slot-Konfig** (nicht Prompts, nicht Task-Daten) als Lesson nach `~/.wood/harness/lessons.json`
  exportiert; andere Projekte importieren opt-in.

## 9. ML-Analogie (bewusst eng geführt)

- **Globaler Lesson-Harness = Pretraining/Trainig** (allgemeine Priors aus vielen Projekten).
- **Projekt-Harness = Fine-tuning** (kleine Diffs am Slot-Config, gemessen an Projekttasks).
- Generationen speichern nur **Diffs** (LoRA-Prinzip; Interface und Engine bleiben frozen).
- Messfenster + Zuverlässigkeitsschwelle = **Early Stopping**; Evolutions-Selektion (3 Kandidaten, messen, 2 verwerfen) ersetzt den Gradienten (statistisch/evolutionär, kein Backprop).
- **Catastrophic Forgetting** = Overfitting an Projekt-Eigenheiten; Guard: globale Priors laufen mit, Rollback via Stammbaum.
- **Holdout-Tasks** im Projekt: nie zur Kandidatenwahl, nur zur finalen Bewertung einer Generation.
- **Explizit ausgeschlossen:** Die Ollama-Modelle selbst werden NICHT fine-tuned.

## 10. Package-Layout und Schichtenarchitektur (WoodHarness als eigenes Produkt)

**Ecosystem-Schichten:** `jsonCasted` (Base-Lib) → `jsonCasted_edit` (Editor-Framework) → **WoodHarness** → WoodJsonJack.
WoodHarness ist host-agnostisch: Es liegt in `src_jh/` und darf **nichts** aus dem WJJ-`src` importieren und
**kein Swing/AWT** — wohl aber `jsonCasted` **und `jsonCasted_edit`** (verifiziert: jsonCasted_edit hat 0
Swing-Imports, ist reiner Editor-Kern; die Schichtordnung erlaubt die Abhängigkeit, und eine TUI ohne Swing
kann jsonCasted_edit mitbenutzen). Die Kopplung an den Host (WJJ-Swing, Settings, Dialoge) läuft ausschließlich
über die SPI:

```
src_jh/de/jare/harness/          // WoodHarness (Produkt), host-agnostisch, kein Swing, kein WJJ-src
  HarnessCalculator.java, CalcContext.java, CalcResult.java, Kind.java
  TaskData.java, TaskTree.java, HarnessModel.java, HarnessInstance.java, HarnessEngine.java
  //   TaskData/TaskTree = persistierte PROJEKTION (Trace) des Laufs, siehe §3
  memory/                  // MEMORY = Runtime-Wahrheit eines Laufs (§3, DESIGN_Quest_WorkOrder.md):
                           //   MemoryQuest (WorkOrder + WorkCache + WorkResponse) — Logik läuft hier unabhängig
  CallLogEntry, metrics/, HarnessLineage.java, EvolutionRunner.java, GlobalWood.java, Lessons.java
  prompts/  rag/  skills/  tools/  signals/  mindset/  io/  model/
  impl/deterministic/  impl/ollama/  impl/hosted/
  spi/HarnessHost.java       // Host-SPI: hostedApiKey, harnessModelJson (JsonEdit-Handover), openInEditor,
                             // askUser, addRunListener — implementiert vom Host (WJJ oder TUI)
  spi/HarnessView.java       // View-SPI: bind(instance, engine) — implementiert vom Host (kein Swing hier)
```

Der Host startet den Harness und übergibt seine JsonEdit-Strukturen:
**WoodJsonJack** (`src/`, Swing) stellt `de.jare.tree.ui.harness.HarnessController` (Host-Impl: WoodSettings-Api-Key,
`loadJsonFile` für editor.open, JOptionPane für askUser) und `HarnessViewPanel implements HarnessView` (Dialog).
Eine **TUI** implementiert später nur `HarnessHost` + `HarnessView` — ohne Swing.

**Plugin-Landschaft (Ausblick, NICHT in diesem Konzept):** WJJ soll langfristig eine Plugin-Plattform werden
(weitere Editoren wie ein LaTeX-Editor ladbar). WoodHarness ist durch die SPI-Grenze bereits herauslösbar;
die TUI ist der zweite Host.

## 11. Projekt-RAG (projekt-lokal, nie global)

Jedes Projekt bekommt eine eigene RAG-Datenbank unter `<projekt>/.wood/rag/` (Chunks + Embedding-Index).
**Ausnahmslos projekt-lokal — nie global.** Der globale Metric-Log bleibt kennzahlen-only; RAG-Texte
wandern niemals in die globale Ebene (vgl. §8).

- **Einbettung:** kleines lokales Ollama-Embedding-Modell (Modelclass `rag`, z. B. `nomic-embed-text`) — alles lokal, kein externer Dienst.
- **Nur ein RAG-Modell gleichzeitig:** Es ist immer nur **eine** `rag`-Modelclass aktiv. **Modellwechsel = Reset:** Beim Wechsel des Embedding-Modells wird die RAG geleert und neu aufgebaut — Skills etc. werden neu gelesen, die RAG-Historie stirbt. Ein Wechsel ist **nur möglich, wenn keine Prompt-Bearbeitung läuft** (kein aktiver Harness-Lauf / Prompt-Fenster in Arbeit); bei laufender Bearbeitung wird der Wechsel verweigert.
- **Deklarierter Fallback:** Die `system`-Modelclass mit `purpose: "rag"` (z. B.
  `{ "provider": "system", "model": "hash-embedding", "purpose": "rag", "size": 0, "costFactor": 0.0, "toolCapable": false }`
  im gebündelten Modell) ist das Hash-Embedding als eigener, persistierter Store
  (`.wood/harness/rag/hash-embedding.json`). `activeRag()` bevorzugt immer ein echtes
  rag-Modell (ollama/hosted); erst wenn keines deklariert ist, greift der `system`-Fallback.
- **Tabellenspalten der Embedding-RAG (Chunk-Tabelle):**

| Spalte | Inhalt |
|---|---|
| `id` / `contentHash` | eindeutige ID + Hash des Inhalts (Dedup, siehe `RAG_PRUNE` unten) |
| `docType` | Dokumenttyp, z. B. `SKILL`, `RESULT`, `FILE` (§12) |
| `document` | der Inhalt selbst (Text des Chunks) |
| `meta` | `{taskId, aufrufId, taskType, kind, score, ts, scope, source}` (bei SKILL: `skillId, descIndex, scope, source`) |
| `embedding` | Vektor der aktiven `rag`-Modelclass |
| **RAG-Defaults** | globale Default-Spalten/Konfig pro RAG: `topK`, `minScore` (Schwelle für STORE und Retrieval), `maxChunks` (Größenbudget), `ttl` |
- **Drei RAG-Kalkulatoren** (neue Kinds, Interface unverändert):

| Kind | Aufgabe |
|---|---|
| `RAG_STORE` | Chunk ablegen: Inhalt + Metadaten `{taskId, aufrufId, taskType, kind, docType, score, ts, contentHash}` |
| `RAG_RETRIEVE` | Relevante Chunks suchen — **nur über Vektor-Ähnlichkeit** (Embedding-Cosine), top-k mit hartem Budget → landet als DATA-Segment in der Prompt-Liste des RelevanceCalculators |
| `RAG_PRUNE` | Veraltetes entfernen: contentHash-Dedup, Supersede-Kette (neuerer Chunk zum selben taskId macht ältere obsolet), Score-Pruning, Größenbudget; läuft z. B. nach jedem CLOSE |

- **Schreiben nur bei Erfolg:** RAG_STORE schreibt nur, wenn EVALUATE `score ≥ Schwelle` meldet (konfigurierbar), sonst landet das Ergebnis nur im Log.
- **Vertrauen:** Retrieval gewichtet `score × similarity`; EVALUATE kann „Quelle war RAG-Chunk mit Score X" mitbewerten.

## 12. Skills: global lagerbar, projekt-lokal importiert/approved, Description als RAG-Chunks

- **Ablage:** Skills können **global** liegen und werden **gezielt oder pro Projekt** importiert/approved;
  das Projekt kann aber auch eigene Skills haben. Konkrete Pfade mit Typ-Segment (der User hat volle
  Kontrolle auf Dateiebene — Skills sind normale Dateien/Ordner, direkt anleg-/editier-/löschbar):
  - global: `~/.wood/skills/skill/`
  - projekt-lokal: `<projekt>/.wood/skills/skill/`

  Der Typ-Ordner `skill` ist bewusst nur der erste unter `.skills/` — weitere Typen (z. B. andere
  Doc-Arten) können später daneben liegen, ohne die Struktur zu ändern.
  **Sichtbar im linken Projektbaum:** Der Partition-Typ `skill` mountet beide Ordner im Sidebar-Tree
  (lokal editierbar, global readonly zum Browsen/Importieren) — siehe `CONCEPT_ProjectView.md` §2/§3.
- **Import = RAG-Eintrag:** Wird ein Skill importiert bzw. lokal approved, wird er in die **Projekt-RAG** geschrieben mit `docType = SKILL`.
- **N Descriptions = N RAG-Chunks:** Anders als übliche Harnesses muss der Skill seine Description nicht im Fenster halten — jede Description wird als **eigener RAG-Chunk** abgelegt (Metadaten: `{skillId, docType: SKILL, descIndex, scope, source}`). Beispiel: Desc 1 beschreibt, dass der Skill greift, wenn der User **sucht/analysiert** (scope `search`), Desc 2, wenn der User **Änderungen vornehmen** will (scope `edit`). Getrennte Scopes, getrenntes Matching gegen den User-Prompt — aber **ein Skill**.
- **Matching:** RAG_RETRIEVE matcht das AUFTRAG-Segment (User-Prompt) gegen die SKILL-Chunks *pro Scope*; der RelevanceCalculator baut daraus das SKILL-Segment der Prompt-Liste — als Verweis auf die Skill-ID, nicht als Volltext (der Volltext liegt in der RAG).
- **SKILL-Quest am START der main loop (§15.6):** Puzzle-Sequenz `[skill.collect, skill.match]`. `skill.collect`
  lädt die SkillRegistry (global + projekt-lokal) und zählt sie in den WorkCache. `skill.match` matcht den
  User-Prompt per Cosinus gegen **alle** SKILL-Descriptions in der RAG des gewählten Embedding-Modells —
  optional gefiltert nach Namen (`filter`, kommasepariert = ODER) und mit Akzeptanzschwelle `minSimilarity`
  (default = RAG-Default). Alle Treffer landen im laufenden Speicher (WorkCache: `skills.matched`,
  `skills.matched.count`, `skill.match.<skillId>`, `skills.matched.detail`). `embedModel` wählt die
  rag-Modelclass (z. B. `manutic/nomic-embed-code:latest`, Fallback purpose `rag`).
- **Ein RAG-Store pro Embedding-Modell:** Die Stores liegen keyed by `modelName` in der Instanz —
  **zwei rag Modelle = zwei getrennte DBs**, persistiert je Modell als `.wood/harness/rag/<model>.json`.
  `RagStore.retrieve(query, docType, topK, minScore)` filtert den docType **vor** top-k.

## 13. Tooling & Composite Calculators (WORK-Zugriff)

Der WORK-Kalkulator muss auf Tooling zugreifen können. Grundsätzliche Festlegung: Das WJJ-Tooling ist
**standardmäßig ein MCP-Server — im Harness binden wir es als direkte Java-SST (in-process) an**, kein
MCP-Hop. Über dasselbe Interface können später aber auch MCP-backed Tools eingehängt werden.

### Tool-Katalog mit Scopes

```java
interface HarnessTool {
    String name();          // z. B. "fs.read", "git.commit"
    String scope();         // Domäne: fs | git | process | search | editor
    JsonSchema args();      // hartes Schema
    ToolResult run(ToolArgs a);
}
```

Standardaktionen: `fs.*` (read/write/list/delete — sandboxed auf das Projekt), `process.*` (Tests/Build
laufen lassen), `git.*` (status/diff/log/add/commit), `search.*` (grep/semantische Suche), `editor.*`
(open im Tab).

### Berechtigungsebene für Agenten

- **Alle lesenden Tools** dürfen im Modus **`automode`** laufen (nie genehmigungspflichtig).
- **Schreibende Tools** sind nach **Kategorie** aufgeteilt:
  `editor` (lokal im Editor), `disk-in` (Festplatte innerhalb des Projekts), `disk-out` (Festplatte
  außerhalb des Projekts), `external` (externe Dienste/Netz), `system` (Systemebene).
- Pro Kategorie gibt es eine **Einstellung: `nein` | `fragen` | `automode`** (Projekt-Konfig).
  Bei `fragen` erscheint eine **UI-Genehmigungsabfrage** (welches Tool, welche Kategorie, welcher Task).
- Jedes Tool trägt weiterhin ein Risk-Level (`read` / `write` / `destructive`); `destructive` (z. B.
  `git.commit`, Löschen außerhalb des Projekts) ist immer mindestens `fragen`, auch wenn die Kategorie
  auf `automode` steht.

### Das „zu viele Tools"-Problem: Composite Calculators + Exposure-Budget

Wie der Executor aus dem Tooling die richtigen Tools herauszieht, ist gelöst über **zwei Mechanismen**:

1. **Composite Calculators:** Jeder Kalkulator darf selbst als **Teilbaum von Komposit-Kalkulatoren**
   auftreten — Kalkulatoren bilden also selbst einen Baum (wie die Tasks). Tools sind nach Domäne in
   Komposit-Kalkulatoren gruppiert (`FsTools`, `GitTools`, `ProcessTools`, `SearchTools`); ein Komposit
   exponiert nur die kleine, feste Sub-Schnittstelle seiner Kinder. Der Treiber behandelt ein Komposit
   wie eine Task-Zerlegung: Kinder werden als Sub-Kalkulatoren ausgeführt.
2. **Exposure-Budget:** Pro WORK-Aufruf werden höchstens **K Tools (z. B. 5)** als JSON-Schemas in den
   Prompt serialisiert — ausgewählt nach Task-Typ × Scope (gleiches Adressierungsmuster wie Skills/RAG,
   siehe §12), vom Treiber hart gedeckelt. Das kleine Modell sieht nie den ganzen Katalog, nur die
   passenden Tools.

`CalcContext` trägt damit eine **Facade** (`HarnessTools`), nicht den Roh-Katalog: `tools.allowed(taskType)`
liefert die bounded Auswahl, `tools.call(name, args)` führt mit Permission-Check aus.

### Tool-Call-Loop, Signale und compact (AI-Kalkulatoren)

- **Tool-Fähigkeit deklariert die Modelclass:** `investigation`, `edit` (und `plan`) tragen
  `toolCapable: true` im `modelclasses`-Mapping; `evaluation`/`rag` typischerweise nicht. Der Treiber
  weiß daraus, ob das Exposure-Budget gilt.
- **Bounded Tool-Loop im AI-Kalkulator:** Ein Kalkulator mit `impl: "ai"` fährt eine ReAct-Schleife —
  Modell nennt Tool aus dem exponierten Katalog (max. K), Treiber führt mit Permission-Check aus,
  Tool-Ergebnis kommt als nächster Prompt-Bestandteil zurück. Gedeckelt durch neues Abort-Limit
  `maxToolCalls` (neben maxIterations/maxDepth/maxRetries).
- **Signale als modellierte Methoden:** Jeder `HarnessCalculator` im Modell kann ein **`on`-Mapping**
  tragen: `Signal → Child-Calculator`. Feste Signal-Vokabel des Treibers: `TOOL_RESULT`, `TOOL_ERROR`,
  `ANSWER_RECEIVED`, `ANSWER_VERBOSE`, `RETRY`. Beispiel: `TOOL_ERROR → CHECK` (Retry), oder eine eigene
  ReAct-Methode — konfigurierbar pro Slot, nicht hartkodiert.
- **`compact`-Methode:** Bei `ANSWER_VERBOSE` („brauchbar aber überschwänglich") kann optional eine
  `compact`-Methode am Kalkulator die bisherigen Calls + Antworten nachträglich über eigenen Prompt
  verdichten. Das Ergebnis landet als HISTORY-Segment mit Markierung **`[compacted]`** im nächsten
  Versuch — hart gedeckelt durch das HISTORY-Budget (max. 3 Segmente, §4).
- **Catch-Kalkulatoren (analog catch-Block):** Jeder `HarnessCalculator` im Modell kann optional ein
  **`catch`-Mapping** tragen: Fehlertyp → Catch-Kalkulator. Fehlertypen (Treiber-Vokabel):
  `MODEL_UNAVAILABLE` (Provider-Ausfall, §2), `SCHEMA_VIOLATION` (JSON-Parse-Fail), `TOOL_ERROR`,
  `TIMEOUT`, `LIMIT`, `ABORTED`. Der Treiber fängt den Fehler des Blatts, loggt ihn und ruft den
  Catch-Kalkulator (z. B. Fallback auf deterministischen Slot, Retry mit anderem Provider). Die globale
  Endlos-Schutz-Quest (`ABORT`) bleibt davon unberührt und läuft zusätzlich in jedem Loop.
- **`LIMIT`-Ausnahme:** Ein Kalkulator kann im Ausnahmefall **bis zu 2 extra Zähler genehmigen**
  (z. B. 2 zusätzliche Tool-Calls über `maxToolCalls` hinaus), wenn er es **begründet** (Begründung landet
  im Log); alternativ ruft er **`compact` + Abbruch** auf (Antwort verdichten, dann kontrolliert stoppen).

## 14. Harness-API — die Operationen, die Kalkulatoren am Treiber aufrufen können

Alles läuft über `CalcContext ctx` (Facades, nie Roh-Zugriff). Direkt in §2–§13 genannt oder dort
abgeleitet; mit `*` markiert: bisher nicht explizit erwähnt, aber benötigt.

```java
ctx.task        // TaskNode des aktuellen Aufrufs
  .getId() .getTaskType() .getStatus() .getScore() .getAttempt()
  .getCalculatorLog()                 // eigene History (HISTORY-Quelle, §4)
  .addSubtask(taskType, title)        // SPLIT / COMPLETE (Reasoning-Subtask)
  .rewriteAsSummary()                 // SPLIT: Task wird Zusammenfassungsaufgabe
  .setStatus(status) .setScore(0..100)// EVALUATE
  .appendPromptSupplement(text)       // CHECK: Retry mit verbesserter Aufgabenstellung
  .close(artifact)                    // CLOSE: finalisieren + Status nach oben rollen
  .parent1() .parent2()               // Aufruf-Kette (§6)

ctx.prompts     // Prompt-Liste (§4)
  .relevance(taskType, attempt, kind, modelVersion)  → List<PromptSegment>   // RELEVANCE
  .current()                          // die eigene, bereits assemblierte Liste

ctx.tools       // HarnessTools-Facade (§13)
  .allowed(taskType)                  // bounded Auswahl (max. K, Exposure-Budget)
  .call(name, args)                   // Permission-Check + Ausführung → ToolResult
  .requestApproval(tool, category, reason) → boolean   // * UI-Genehmigung bei Einstellung "fragen"

ctx.signals     // Signal-Vokabel (§13)
  .emit(TOOL_RESULT | TOOL_ERROR | ANSWER_RECEIVED | ANSWER_VERBOSE | RETRY)  // → on-Mapping

ctx.catch       // Catch-Kalkulatoren (§13)
  .handle(MODEL_UNAVAILABLE | SCHEMA_VIOLATION | TOOL_ERROR | TIMEOUT | LIMIT | ABORTED)
  .approveExtraCounters(n ≤ 2, justification) → boolean   // * LIMIT-Ausnahme, Begründung ins Log
  .compact()                          // * ruft compact-Calculator, Ergebnis als [compacted]-HISTORY
  .abort(reason)                      // * kontrollierten Abbruch einleiten

ctx.limits      // ABORT-Zähler (§2, §5 abortLimits)
  .getCounter(iterations|depth|retries|toolCalls) .remaining(name) .isAborted()

ctx.rag         // Projekt-RAG (§11)
  .store(docType, document, meta)     // RAG_STORE (nur bei score ≥ minScore)
  .retrieve(embedding, topK)          // RAG_RETRIEVE — nur Vektor-Ähnlichkeit
  .prune()                            // RAG_PRUNE

ctx.skills      // Skills (§12)
  .importSkill(source, scope)         // * Import/Approve → SKILL-Chunks in die RAG
  .skillChunks(skillId, scope)        // * Skill-Descriptions als Chunks lesen

ctx.mindset     // Mindset der AI (§16) — global, kategorisiert
  .get(category)                      // * Mindset einer Kategorie lesen (z. B. "analysis", "answer")
  .set(category, text)               // * AI legt User-Vorliebe ab; max. 1024 Chars, nur Warnung bei Überschreitung

ctx.metrics     // Kennzahlen (§6, §8)
  .logCall(metrics)                   // lokaler Roh-Log + globales Aggregat (count/sum/max/min/ema, M×3)
  .stats(slotSignature, depth)       // lokale Sicht
  .globalPriors(slotSignature)        // * globale Sicht, read-only

ctx.lineage     // Stammbaum / Evolution (§7) — nur nach Lauf-Ende (Feedback-Schleife)
  .proposeSwap(slotId, newImpl, reason)   // Kind-Version erzeugen, wirksam ab nächstem Lauf *
  .requestEvolution(questId, candidates[3])  // 3 parallele Kandidaten an evolvable Quest *
  .cloneWithStats(resetSlots[])       // Kind erbt Kennzahlen, mutierte Buckets reset *
  .rollbackTo(versionId)              // * Rollback auf ältere Version

ctx.model       // Modelclass (§2, §5)
  .modelclass()                       // { provider, model, costFactor, toolCapable, available }
  .isProviderAvailable()              // * Provider-Ausfall merken/marks (§2)

ctx.ids         // interne Zähler (§6)
  .nextTaskId() .nextAufrufId()       // persistierter nextId

ctx.ui          // * neu: Harness-Fenster
  .notify(text) .focusTask(taskId) .askUser(question, options) → answer   // Genehmigung/Info
```

## 15. Entschiedene Punkte (früher offen)

1. **Abbruch-Defaults — entschieden:** `maxIterations: 50`, `maxDepth: 5`, `maxRetries: 3`,
   `maxToolCalls: 10`. Diese finalen Defaults stehen im gebündelten Modell
   (`assets/harness/harness-model.json`) und sind die Code-Defaults in `HarnessModel`;
   pro Projekt überschreibbar via `abortLimits` im eigenen `harness-model.json`.
   (Die Werte im §5-Beispiel waren illustrativ und sind jetzt genau diese finalen Defaults.)
2. **UI des Harness-Fensters — entschieden:** eigener Dialog `HarnessViewPanel` (Live-Taskbaum
   mit Status-Farben/Score-Badges, Detail-Pane mit Kalkulator-Protokoll pro Knoten), geöffnet
   über das Harness-Menü in `JackMainMenu` („Show Harness Window“; „Run Task…“ startet einen
   Lauf gegen das aktuelle Projekt). Kein eigenes Andock-Panel.
3. **Task-Baum als plain POJO im Harness (entschieden, revidiert — ehemals EditTree, §10.11):**
   `TaskData` ist ein plain Data-Object; JSON (`toJson/fromJson`) ist direkt die Persistenzform.
   Jede Mutation feuert Change-Events (Subtask-Events bubblen zur Root, die `HarnessInstance` an die
   UI durchreicht). Pro atomarem Kalkulator-Schritt hängt der Engine einen `CalcCall` an `calls[]`
   (input, payload, loopAction) — die Datenbewegung (Input→Output) ist damit direkt im Baum sichtbar.
4. **Schichtung Runtime vs. Projektion (entschieden, §3):** `de.jare.harness.memory` (MemoryQuest /
   WorkOrder / WorkCache / WorkResponse) + `HarnessInstance` sind die **Runtime-Wahrheit** eines Laufs;
   `TaskData` ist die **persistierte Projektion** — Struktur + überschreibbare Status-Zelle
   (status/score/attempt, Fortschrittsbalken-Semantik) + append-only Call-Log (`calculatorLog[]`) +
   projizierte Kalkulator-Schritte (`calls[]`). Der Engine mutiert die Runtime; TaskData-Mutationen
   laufen als Commands über die Command-History (§18), die Change-Events feuert. TaskData ist der Trace, nie der State.
5. **Steuerung objektorientiert via HarnessAction (entschieden):** Ein Kalkulator steuert den Automaten
   nicht über Decision-Strings, sondern indem er ein **`HarnessAction`**-Objekt im `CalcResult` erzeugt.
   Das Interface liegt in `de.jare.harness`, die Repräsentanten in **`de.jare.harness.main.actions`**
   (`None`, `Split(prompts, parts)`, `ReasoningSubtask`, `Retry(reason)`, `Abort(reason)`; Factory
   `Actions.fromDecision` für das Legacy-Mapping) — neue Actions werden dort als neue Implementierungen
   des Interfaces ergänzt.
   Die Action trägt die Payload (z. B. die N atomaren Subprompts bei Split). Der Driver führt sie
   polymorph aus: `action.execute(driver, task, result)` auf dem `HarnessDriver` (implementiert vom
   `HarnessEngine`) — keine if-Kaskaden auf Strings. Der `decision`-String bleibt nur als
   serialisierte Log-Form; `HarnessAction.fromDecision` mappt ihn zurück. Ergebnisse zwischen
   Kalkulatoren einer Puzzle-Sequenz laufen über den WorkCache (`ctx.workCache()`).
6. **Freie Loop-Konfiguration (entschieden, Details + Umsetzungsplan in `docs/working/DESIGN_Loops.md`):**
   Die Main-Loop des Treibers ist nicht mehr hartkodiert, sondern als benannte **Loops** in der
   Modell-JSON konfigurierbar (`loops[]`, §5); fehlt sie, gilt die bisherige harte Reihenfolge als
   default `"main"`. Jeder Loop ist eine Liste von **LoopItems** `{ id, kind, loop?, trigger, skipAfter? }`
   mit festem Attributsatz; `trigger` ∈ `START | EXECUTE | CATCH | CLOSE` (default `EXECUTE`) steuert den
   Lifecycle: START einmalig beim Eintritt, EXECUTE pro Iteration, CATCH bei **fachlichem** Fehler,
   CLOSE einmalig beim Verlassen (finally — CLOSE feuert immer, auch nach CATCH und Break).
   **Main-START mit GUARD + SKILL (nur in `"main"`, nicht im Subloop):** Der `"main"`-Loop startet
   mit `{ kind: "GUARD", trigger: "START" }` (Entry-Guard: blanker Prompt oder kein verfügbares Modell
   → DOMAIN-`ErrorSignal`, CATCH feuert) und `{ kind: "SKILL", trigger: "START" }` (Slot mit dem
   benannten Kalkulator `skill.collect`: prüft und sammelt die aktuellen Skills der SkillRegistry
   (global + projekt-lokal) in den WorkCache — `skills.count`/`skills.ids`/`skills.descriptions`).
   Der `"sub"`-Loop behält sein `ABORT`-START. Fällt `loops[]` ganz weg, baut `defaultMainLoop()`
   GUARD+SKILL programmatisch, `defaultSubLoop()` das alte ABORT-START.
   **Zwei Action-Kanäle, klar getrennt:** die fachliche `HarnessAction` (Was passiert am Task —
   Split/Retry/Abort, §15.5) und die neue **LoopAction** (Wohin geht der Flow) im `CalcResult` —
   `Continue` (nächstes Item), `Restart` (aktueller Loop ab erstem EXECUTE-Item neu; START feuert
   nicht erneut), `Break` (aktueller Loop verlassen, CLOSE läuft, Rückgabe an den Aufrufer),
   `SubLoop(loopId)` (benannten Loop auf den Call-Stack pushen, Depth-Check), `ThrowError(errorSignal)`.
   **`LoopSplit(prompts, loopId)`** (default `loopId="sub"`): der Split legt pro Subtask einen
   **Subloop-Start** an — der in der JSON als Duplikat von `"main"` konfigurierte `"sub"`-Loop
   (Fallback: programmatischer Default-Subloop) —, **keine neue main-Loop**; nach Rückkehr der N
   Subloops werden die Consumption-Deltas (Slot + N Kinder) summiert und als aktuelles Output geschrieben.
   Interface `LoopAction` in `de.jare.harness`, Repräsentanten in `de.jare.harness.main.actions`.
   **Fehlerkanäle als Daten, nie als Throwable:** `ErrorSignal { kind: DOMAIN | TECHNICAL, reason,
   source }` — DOMAIN (Kalkulator meldet fachlichen Fehler, z. B. kein valides JSON vom Modell)
   feuert CATCH; TECHNICAL (Bug/Infrastruktur — Provider nicht erreichbar, NPE, Codec-Fehler)
   überspringt CATCH, setzt die Quest hart auf FAILED und entrollt bis ganz oben. Kein `Throwable`
   überschreitet die Loop-Grenze: Die Engine fängt in genau einer Stelle (Kalkulator-Aufruf in
   `runNode`) und verpackt in ein TECHNICAL-`ErrorSignal` (ggf. aus `HarnessException`, §13-Typen
   bleiben das Vokabular); ein äußerster Fang in `HarnessEngine.run` garantiert das auch für Code
   außerhalb des Loops. `maxIterations` zählt EXECUTE-Iterationen global über alle verschachtelten
   Loops, `maxDepth` begrenzt die SubLoop-Verschachtelung. Guards (z. B. RAG_STORE erst ab
   `minScore`, SUMMARIZE nur mit Children) sitzen in den Kalkulatoren, Schwellen als Slot-Params —
   nicht mehr als Konstanten in der Engine.
   **`skipAfter` (entschieden):** optionales Item-Attribut `skipAfter: [itemIds]` — feuert eines der
   gelisteten Items in derselben EXECUTE-Iteration und steuert (nicht-CONTINUE-LoopAction), wird
   dieses Item in dieser Iteration übersprungen. Die `steered`-Menge ist pro Iteration frisch
   (z. B. `main`: complete/work/rag_store/summarize mit `"skipAfter": ["split"]`; evaluate/check
   bewusst nicht). **Per-Iteration-Reset (entschieden):** zu jeder EXECUTE-Iteration werden transiente
   Werte zurückgesetzt (`ClearScore`-Command; `promptSupplement` bleibt als Retry-Feedback stehen),
   `ctx.iterationCallBase` = Call-Index am Iterationsanfang. **Stagnations-Guard (entschieden):** ab
   Iteration 2 feuert bei exakt gleicher Iterations-Signatur (steered + Kinder-Titel + letztes
   CHECK-Vergebnis) und nicht besserem Score ein DOMAIN-`ErrorSignal` („stagnation: … ich finde
   diese Antwort nicht ausreichend“) → CATCH.

## 16. Mindset of the AI (nur global, analog zu Skills)

- **Ablage nur global:** `~/.wood/mindset/` (§12-Pattern analog zu `.skills/skill/`) —
  **nie projekt-lokal, nie in die Projekt-RAG**. Der User hat volle Kontrolle auf Dateiebene.
- **Inhalt:** der Mindset der AI, darin legt die AI auch die **Vorlieben des Users** ab.
- **Kategorien:** verschiedene Kategorien, die **verschiedene Kalkulatoren lesen** können — adressiert
  über `ctx.mindset.get(category)` (§14) bzw. als Segment in der Prompt-Liste (RelevanceCalculator
  kann eine Mindset-Kategorie als SKILL/SYSTEM-Segment ziehen). Beispiele:
  - Kategorie `analysis`: „Starte die Analyse in drei Rollen: technisch, kreativ, wirtschaftlich"
  - Kategorie `answer`: „Antworte wie ein Mathematiker" (**wird zuerst getestet**) / „wie Captain Hook"
    / „Peter Pan" / „Jack Sparrow" …
- **Schreibrecht:** die AI selbst legt Vorlieben via `ctx.mindset.set(category, text)` ab.
- **Limit:** max. **1024 Chars** pro Eintrag — bei Überschreitung nur eine **Warnung**, kein Abbruch.

## 17. Projektgedächtnis (ProjectMemory) + Chat-Befehle (entschieden)

**Drei Ebenen des Gedächtnisses, klar getrennt:**

| Ebene | Inhalt | Ablage |
|---|---|---|
| Run-Gedächtnis | WorkOrder/WorkCache/WorkResponse eines Laufs | RAM, flüchtig (`de.jare.harness.memory`) |
| Projektgedächtnis | Chat-Verlauf + Nuggets über Runs hinweg | `<projekt>/.wood/harness/memory.json` (neu, §17) |
| Globales Gedächtnis | Metriken, Lessons, Mindset — kennzahlen-only | `~/.wood/…` (§8, §16) |

- **Ablage:** `<projekt>/.wood/harness/memory.json`, atomar via `AtomicFileWrite` (wie `lineage.json`).
  `HarnessService` kennt `projectDir` bereits — **kein neues Host-API nötig**, der Host übergibt den
  Projektpfad wie gehabt. Nie global: Chat-Texte und Nuggets wandern niemals nach `~/.wood` (§8-Prinzip).
- **Eintrag (Nugget):** `{ id, ts, kind: CHAT | NUGGET | DECISION, role?, text, source?, ttlMs?, uses, hits }`
  - `CHAT`: User/Assistant-Paar des Chatverlaufs (`role: user|assistant`).
  - `NUGGET`: Fakt, den ein dedizierter Kalkulator (eigener Slot in der Loop, §15.6) aus dem Run extrahiert; `source` = Kalkulator-Name.
  - `DECISION`: stehende User-Entscheidung (z. B. „nicht mehr commiten“, „ab jetzt nach jedem Schritt commiten“), z. B. via `/decide <text>`; lange TTL (90 Tage), wird als **SYSTEM-Segment** in jeden Folge-Prompt eingespeist.
  - `uses` / `hits`: Feedback-Felder — wie oft das Nugget in einen Folge-Prompt eingegangen ist (`uses`) und wie viele dieser Runs mit `score ≥ Schwelle` endeten (`hits`). **Das ist die konstruierte erste Ableitung der Kostenfunktion** (ML-Analogie §9): damit lässt sich nicht nur der Slot/Loop, sondern **jeder Kalkulator scoren** — auch Nugget-Produzenten und -Konsumenten laufen über dieselbe Metric-Pipeline wie §7/§8.
- **Verfall („gestern stört nicht heute"):** TTL pro Eintrag (`ttlMs`, Default z. B. 7 Tage CHAT, länger NUGGET; `0` = nie), plus explizite Steuerung via `/clear` und `/forget <id>`. Später optional score-basiertes Verdrängen bei Größenbudget (niedriges `hits/uses`-Verhältnis zuerst).
- **Einspeisung in Prompts:** CHAT-Einträge als **HISTORY-Segment** (Budget `promptBudgets.HISTORY` greift automatisch), NUGGETs als DATA-Segment, DECISIONs als **SYSTEM-Segment** — alles lesbar auch direkt über `CalcContext`, **getrennt von der RAG** (RagStore bleibt eigener Zyklus, §11).
- **Chat-Befehle:** eigener Service **`de.jare.harness.main.chat.ChatCommandService`** (Tendenz: immer mehr `/cmd`). Vor jedem Run prüft der Service, ob die Eingabe mit `/` beginnt: `/clear` (ProjectMemory leeren), `/forget <id>`, `/decide <text>` (DECISION anlegen), `/decisions` (Liste `<id> <text>`), `/memory` (Liste), `/help` … Kein `/`-Prefix → normaler Harness-Run. Die UI bleibt dumm: Enter/Ask-AI → Handler → `ChatCommandService.dispatch(input)` entscheidet Befehl vs. Run. Das Popup-Menü der KI-Pane (host-seitig) ruft nur dieselben Service-Befehle — keine doppelte Logik.

## 18. Command-History für TaskData-Mutationen (entschieden)

**Grundsatz:** `TaskData` wird **nie direkt mutiert** — jede Änderung läuft als **`TaskCommand`**
(Record, JSON-serialisierbar) über einen **Command-Dispatcher**, der das Command ausführt, in die
**Command-History** der laufenden MemoryQuest einträgt und genau einmal den Change-Event feuert.
Die History ist reines Audit/Protokoll (noch **kein Undo**), Commands sind Daten — ein späteres
Undo/Redo ergänzt nur `undo()` an den invertierbaren Commands, ohne Redesign.

1. **Facade gegen Umgehung (entschieden):** Kalkulatoren sehen über `CalcContext.task()` nur noch
eine Read-Only-Fassade **`TaskView`** (Getter: id/taskType/title/**prompt**/status/score/attempt/
children/depth/promptSupplement/calls). `prompt` ist der Modell-Prompt-Text (default = title;
Reasoning-Subtasks tragen im Titel „reasoning about X“, im Prompt den Originaltext) — getrennt
vom Anzeige-Titel. Die zwei externen Mutationsaufrufe werden in Commands verlagert:
`appendCalcCall` (Engine-seitig, HarnessEngine.runNode) und `close` (CLOSE-Kalkulator) laufen über
einen Command-Kanal auf `CalcContext` (z. B. `ctx.commands().apply(new CloseTask(artifact))`).
Damit ist „keine direkten Änderungen" keine Konvention, sondern durch die Schnittstelle erzwungen.
2. **Composite-Commands (entschieden):** `handleSplit` erzeugt **ein** Command `SplitInto(loopId,
prompts[])` — atomar `rewriteAsSummary` + N×`addSubtask` + Statuswechsel, **ein** History-Eintrag,
**ein** `fire()`. Der Command umfasst nur die Baum-Mutation; das Ausführen der N Subloops bleibt
Engine-Flow. Die erzeugten Child-IDs werden im Command mitgeführt.
3. **Kein Undo jetzt (entschieden):** Commands werden aufgezeichnet, aber nicht invertiert.
Voraussetzung fürs spätere Undo ist nur, dass jedes Command ein Daten-Record mit `invertible`-Feld ist.
4. **Lebensdauer der History (entschieden):** pro **User-Call** auf der `MemoryQuest` (RAM), weg mit
der WorkResponse. **Keine** volle Persistenz in `<projekt>/.wood/harness/memory.json` — `calls[]` im
TaskData speichert bereits jedes Kalkulator-Ergebnis, eine persistente Command-History wäre doppelt
gemoppelt. Persistiert wird später höchstens ein bounded tail (Cap), falls Audit über Sitzungen
gebraucht wird.
5. **Invertible-Flag: default true, Demotion per Pull-Scan (entschieden):** Jedes Command startet
mit `invertible=true`. Fällt der **Trigger einer Systemmutation zu Opfer** (LoopItem per Evolution
aus der Loop-Konfig entfernt/geändert), wird bei der Undo-/Validierungs-Auswertung **lazy gegen die
aktuelle Loop-Konfig geprüft** (Pull, nie Push-Event): Entry-Key ist das Tripel
**`loopId / loopItemId / trigger`** (gleiches Schlüssel-Tripel wie `CallLogEntry`; LoopItem-IDs sind
nur pro Loop eindeutig — `main` und `sub` teilen sich z. B. `"split"` — das Tripel macht sie global
eindeutig). Fehlt Loop oder Item in der aktuellen Konfig → `invertible=false`, dauerhaft im Entry
persistiert. Engine-originierte Commands (z. B. `SplitInto`, Retry) haben keinen LoopItem als Origin
und können zusätzlich **explizit durch den Engine-Dispatcher demotiert** werden — beides nutzt
dieselbe Flag-Mechanik. Beim Config-Load wird pro Loop auf doppelte Item-IDs geprüft (PARAM_ERROR).

**Command-Katalog (Start):** `SetStatus`, `SetScore`, `IncrementAttempt`, `AppendPromptSupplement`,
`AppendCalcCall`, `LogCall`, `AddSubtask`, `CloseTask`, `RewriteAsSummary`, `SplitInto` (composite).
Dispatcher + History liegen im memory-Package; die `TaskData`-Setter werden package-private und
wandern in die Command-Implementierungen.

**Orator-Prinzip (§18.6):** Weder Controller noch Service halten UI-Referenzen. Alle
Oratoren (`TaskData`, `HarnessInstance`, `CommandHistory`, `WorkResponse`) benutzen die
jsonCasted-core-Klasse **`de.jare.tree.control.Orator`** (Swing-frei, src_jh darf jsonCasted
benutzen) und halten ihre Listener **nur weak** — jeder Anmelder muss seinen Listener als
**Feld** festhalten, sonst deregistriert der GC ihn unbemerkt (KI-Pane: `commandListener`/
`responseListener`-Felder; TaskData-Bubble und HarnessInstance-Root-Forwarder sind solche
Felder). Die `CommandHistory` feuert bei jedem `apply` den neuen Entry, die `WorkResponse`
bei jedem `update`; `HarnessService` reicht Registrierungen an die jeweilige MemoryQuest
durch, die UI (KI-Pane) abonniert direkt die Memory-Objekte — Loop-Actions als graue
Zeilen (60% fg + 40% bg) während des Laufs, die terminale Antwort in Normalfarbe.
`HarnessEngine.addListener` bleibt strong — der Engine lebt nur einen Run.
