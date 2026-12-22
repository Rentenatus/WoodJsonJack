# Concept: Search Scopes (Active tab / Bundle / Project) with per-row navigation

**Status: implemented (v1). Not committed.** Implementation notes in §7.

## 1. Starting point

`SearchToolbar.performSearch` scans only the active tab (one `JackTreeModel`).
`SearchResults` carries a single `source` editor for all rows — correct for
active-tab search and parse problems, wrong for multi-scope searches whose rows come from
different trees/files.

## 2. Per-row navigation (key change)

New row model — instead of parallel maps, one item per row with a fallback chain
(not "double standards", but clean inheritance: item entry wins, otherwise default):

```
SearchResultItem { DefaultMutableTreeNode node; String message;
                   TreeFocusComponent source;   // null → results.defaultSource
                   File file;                   // null → editor-based navigation
                   List<String> jsonPath; }     // for file hits: member-key path
SearchResults { String searchText; List<SearchResultItem> items;
                TreeFocusComponent defaultSource; }
```

- Old constructor `SearchResults(text, List<DefaultMutableTreeNode>, source)` remains and builds
  items without extras — old callers (active search, parse problems, validation markers) run
  unchanged with defaultSource.
- `getResults()` still returns the node list (compatibility), `getMessageFor(node)` reads
  from the item.
- Navigation (`SearchResultPanel`, double-click on a row): item with `file != null` → open the
  file (or reuse an existing tab) and select via `jsonPath`; otherwise
  `item.source != null ? item.source : results.defaultSource` → activate tab, select by editId,
  scroll (today's rails).

## 3. Dedup rules (avoid double hits)

The key is the **canonical file path**:
- File is open as a tab → the live version wins (including unsaved edits), the file scan
  produces no second hit.
- Navigation: before opening a new tab, `editorFiles`/`editorTrees` are searched for an existing
  tab of the same file — found → that editor is the source, no new tab.
- Inside a bundle: two synonyms on the same file → first registration wins (`treesByPath`).

## 4. Scopes

Scope combo in the `SearchToolbar`: **Active tab** (default, today's behavior) / **Bundle** /
**Project**.

- **Bundle:** scan all trees of the open `EditBundle` (main + synonyms) — everything in memory,
  synchronous, negligibly expensive. The supplier is wired by `WoodWindow`
  (`bundleEditors()`: tab editors whose tree is in the bundle). Per row: source = tab editor,
  file = tab file.
- **Project:** files from `ProjectDocument.getRoots()` → partitions → recursive `*.json`
  (cap: max file count/size, remainder to FastLog). Per file: tab open → live scan;
  otherwise **transient DOM scan** (`JsonParserService.parse` → `JsonNode` walk, DOM discarded
  afterwards — no EditTree, no sidecar; conforms to the layer-1 decision). Criteria matching
  on the DOM: name = member key, value = node text, type = `_class`; editStatus only for open tabs.
  Hit = item with `file` + `jsonPath`.
- **Progress + cancel (from Project on):** `SwingWorker<SearchResultItem, SearchResultItem>` —
  `doInBackground` iterates files, `isCancelled()` per file, `publish()` per hit;
  `process()` is deliberately empty — the table updates batched in `done()`;
  progress bar (max = file count) + cancel button in the SearchToolbar, only while
  a project search is active. Bundle stays synchronous. Files above the caps (2000 / 64 MB) are
  skipped (no log entry).

## 5. Display

Additional column **"File"** (7 columns: Name, Value, Type, Status, Path, Message, File) —
for Bundle/Project the file name of the row; for Active tab the column falls back to the file of the
active tab (`originFile`, empty only for non-file-backed trees). Pure file hits
(node == null) show the jsonPath segments in Name/Path. History/sort/clear unchanged
(sorting null-safe via the items).

## 6. Implementation steps

1. `SearchResultItem` + `SearchResults` refactor (defaultSource fallback) + panel (item table,
   File column, row navigation, `FileNavigationHandler` for file hits).
2. Scope combo + bundle search in `SearchToolbar` (+ supplier wiring in `WoodWindow`).
3. Project search: worker + progress + cancel + transient DOM scan + dedup + navigation
   (open-or-reuse tab, jsonPath resolution).
4. Tests: `SearchScopesNGTest` (fallback chain, bundle scope with per-row source, project scope
   with tab/file hits and dedup, File column), registered in `wjj_testng.xml`; run suites.

## 7. Implementation notes

- Item shape as in the concept: `SearchResultItem` (node, message, source, file, jsonPath);
  `SearchResults.ofItems(...)` (factory instead of constructor because of erasure), old constructors
  build items with default behavior. Fallback chain in the panel: `item.source` → `results.source` →
  active editor; file hits via `FileNavigationHandler` (`WoodWindow.openFileAndSelect`:
  reuse tab if the file is open, otherwise open it, resolve jsonPath via child names).
- Scope combo in the `SearchToolbar` (ACTIVE_TAB/BUNDLE/PROJECT); `runSearch` package-private for
  tests. Bundle scope synchronous via `WoodWindow.bundleEditors()`; project scope as
  `ProjectSearchWorker` (SwingWorker) with progress bar + cancel in the toolbar, caps
  (2000 files / 64 MB), transient DOM scan per closed file (DOM discarded afterwards),
  dedup via canonical path (open tab wins).
- Panel: 7 columns (… Message, File); double-click navigates per row item (file hits via
  `FileNavigationHandler`, node == null). TableModel is item-based — file hits render and
  sort null-safe (Name/Path from jsonPath, File from item.file; regression test
  `resultPanelRendersFileHitRowsAndSortsThemWithoutNpe`).
- `ProjectSearchWorker.process()` is empty — live table update only in `done()`
  (deviation from concept §4); files above the caps are skipped without logging.
- Tests 6/6 (`SearchScopesNGTest`). Suites: wjj 270/270, harness 183/185 (2 known pre-existing),
  jc 214/214, jce 231/231.

## References (standards) — querying JSON trees

- RFC 9535, JSONPath: Query Expressions for JSON (2024): https://www.rfc-editor.org/rfc/rfc9535.html
