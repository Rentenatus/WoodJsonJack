# Concept: Validation Markers as a Search Result View

**Status: implemented (v1). Not committed.** See §7 for implementation notes.

## 1. Core idea

Validation markers are nothing more than a **result view of the search**: instead of searching for
terms, the search looks for validation messages. The existing search
(`SearchToolbar` → `SearchResults` → `SearchResultPanel`) is extended with a general
**message column**; during validation runs it holds the diagnostics
(severity, code, message). Clicking a row navigates as usual
(`selectNodeInTree`: activate source tab, select node, scroll).

Precedent already exists: parse problems are fed into exactly the same view as pseudo search
results (`new SearchResults("Parse problems: ...", nodes, source)`) via
`ParseProblemsListener.onParseProblems` (`SearchResultPanel.onParseProblems`, WoodWindow.java:216).

## 2. Message column in the search results (general)

- `SearchResults` optionally carries one message per result node:
  `Map<Long /*editId*/, String> messages` (new constructor; old constructor delegates with
  an empty map) + `getMessageFor(EditNode)`.
- `SearchResultPanel.SearchResultTableModel`: column **"Message"** as 6th column and **"File"**
  as 7th column (`columnNames = {"Name","Value","Type","Status","Path","Message","File"}`,
  the File column came with the search scopes, see search-scopes.md §5), `getValueAt`
  case 5 reads `currentResults.getMessageFor(node)` (empty for normal searches). Sorting via
  `getNodeValueForColumn` cases 5/6 follows along; pure file hits (node == null) deliver their
  sort/cell values from the item (Name = last jsonPath key, Path = jsonPath, File = file name).

## 3. ValidationMarkerBridge (wjj, `de.jare.tree.ui`)

- Runner: `EditValidationRunner` + `CoreEditValidatorContributor` (registers, among others,
  `WoodLinkValidator` with `woodlink.dangling`).
- Trigger: history listener on every tab (`CMD_EXECUTED/UNDONE/REDONE` → debounced
  re-validation of the affected tree, ~1 s). The affected tab is resolved via the event source
  (`HistoryEvent.getSource()` → `historyEditors` map in `WoodWindow`), so background tabs too
  (e.g. bundle propagation) validate their own tree; fallback is the active editor. **No manual
  "Validate" entry point** (menu/action still missing — optional).
- Result: `EditValidationResult` → one row per diagnostic: Swing node via
  `JackTreeModel.findNodeByIdAndRange`, message text `"<SEVERITY> <code>: <message>"`,
  `SearchResults("Validation: N errors, M warnings", nodes, sourceEditor, messages)` →
  `searchResultPanel.onSearch(null, results)` + tab switch into the search-result tab
  (same pattern as parse problems, WoodWindow.java:211-224).
- `source` = the tab editor of the validated tree (via the event source through the
  `historyEditors` map, see above). **Bundle membership is thus cleanly resolved**: a click
  switches to the right tab (per-row source in `SearchResultPanel`, fallback result-wide source).

## 4. Bundle rules (checked, see analysis)

- One bundle = own EditTrees per resource; `resolveLink`/`findByPath` are per bundle —
  no ambiguity for links. In wjj anyway only **one** bundle is open at a time
  (`WoodWindow.openBundle` closes the previous one).
  Same file under two synonyms in the same bundle → two trees, `treesByPath` keeps the
  last; marker dedup optional via (originFile, code, message, nodePath).
- **Avoid false positives:** `WoodLinkValidator` reports tree-local `woodlink.dangling`;
  cross-provider links that `EditBundle.resolveLink` resolves are valid though. The bridge
  filters out `woodlink.dangling` diagnostics whose link is resolvable in the bundle.
- **Known limit (documented, not solved):** the change journal lives under
  `journalFor(file)` — the same file in two tabs (standalone + bundle member) shares
  one journal file, last save wins.

## 5. Tree decoration (follow-up stage, optional v1)

Per node worst severity from `EditValidationResult.getByNode(node)` into the tree renderer
(analogous to edit status for parse problems). In v1 only result view + message column.

## 6. Implementation steps

1. `SearchResults`: messages map + getter; `SearchResultPanel`: message column (table model +
   sort path).
2. `ValidationMarkerBridge`: validate(tree) → SearchResults with messages; dangling filter via
   bundle; history debounce; unit test without UI (`validateTree` returns SearchResults directly).
3. Wiring in `WoodWindow`: register bridge per tab history, results into the
   SearchResultPanel + tab switch.
4. Tests: `ValidationMarkerBridgeNGTest` (dangling this::99 → row with message; bundle case
   dep::5 → filtered; message column in the panel), registered in `wjj_testng.xml`.
5. Run suites (wjj/harness/jc/jce).

## 7. Implementation notes (deviations / findings)

- `EditValidationRunner.validate(tree, null)` previously returned an empty result (descriptor
  gate) — tree validators do not need the descriptor (they null-guard themselves). Runner adjusted:
  tree validators now also run without a descriptor, node validators still only with one.
- The runner constructor already registers the `CoreEditValidatorContributor` itself —
  re-adding `addContributor` (identity-equals) duplicated all diagnostics. The bridge uses the
  bare constructor.
- Message column: `SearchResults` carries `Map<editId, message>` (old constructor compatible),
  panel shows 7 columns (… "Message", "File" — File came with the search scopes), empty for
  normal searches. File hits (node == null) render null-safe from the item
  (regression test in `SearchScopesNGTest.resultPanelRendersFileHitRowsAndSortsThemWithoutNpe`).
- Bridge filters `woodlink.dangling` when `EditBundle.resolveLink` resolves the link at session
  level (cross-provider is tree-locally "dangling" but valid in the bundle).
- Wiring: `WoodWindow` attaches the bridge as history listener to every tab (debounced 1 s,
  `flush()` for tests) and to `searchResultPanel` + tab switch (same pattern as
  parse problems).
- Tests 5/5; suites: wjj 270/270 (incl. search-scope tests), harness 183/185 (2 known
  pre-existing), jc 214/214, jce 231/231. Tree decoration (severity coloring) remains a
  follow-up stage (§5).

## References (standards, 2025–2026) — diagnostics & marker views

- LSP diagnostics — push vs pull model: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_diagnostic
- VS Code Language Server Extension Guide (Problems view): https://code.visualstudio.com/api/language-extensions/language-server-extension-guide
