# Concept: Wood Links in the Editor Core and the Object Pane

**Status**: phase A implemented (jsonCasted_edit, branch `feature/woodLinks`, commits 4b8b899–89554b7), phase B implemented (WoodJsonJack, branch `feature/fieldsPane`, commit 6c12e7b) — the fields pane has been called **Object Pane** since the rename (it shows the object with its fields; classes `JsonJackObjectPane`/`JsonJackObjectTableModel`, tab label "Object"). Both branches are merged to develop; the selection semantics remain open (chapter 6). Both panes are sandbox views: changes are never written back into the EditNode (chapter 5.1) — with four exceptions: renames in soft mode as free text resp. in hard mode via the candidate combo box, primitive values in both modes, the jsonField combo (field selection of the parent description) in both modes, and the creation of missing fields (AddNodeCommand) in the object pane.
**Affected projects**: `jsonCasted_edit` (phase A, editor core), `WoodJsonJack` (phase B, Swing UI)
**Dependencies**: `JsonTreeConverter`, `EditTreeWriter`, `EditTree`, `EditNodeObject`, `EditLinkingSet`, `JsonModelDescriptor`, `JsonTerms`
**Precondition**: phase A before phase B — the object pane's combo box filters object instances that the editor still loses today.

---

## Table of contents

1. [Starting point](#1-starting-point)
2. [Target state](#2-target-state)
3. [Phase A: Wood links in the editor core](#3-phase-a-wood-links-in-the-editor-core)
4. [Phase B: Object pane](#4-phase-b-object-pane)
5. [Selection and focus semantics](#5-selection-and-focus-semantics)
6. [Open points / deliberately deferred](#6-open-points--deliberately-deferred)
7. [Effort and order](#7-effort-and-order)
8. [Risks](#8-risks)
9. [Implementation notes (deviations from the concept)](#9-implementation-notes-deviations-from-the-concept)
10. [editString: display templates as annotation (added later)](#10-editstring-display-templates-as-annotation-added-later)
11. [Dependencies mode: right pane as link target viewer](#11-dependencies-mode-right-pane-as-link-target-viewer)
12. [Link leaf compaction in the Swing tree (feature/link-leaf-compact)](#12-link-leaf-compaction-in-the-swing-tree-featurelink-leaf-compact)

---

## 1. Starting point

### 1.1 Link system in jsonCasted (working)

An object can be linked N times during deserialization. Writer and parser resolve this via
metadata members defined in `JsonTerms`:

```
"_woodObjectId": "123456"        // term: TERM_WOOD_OBJECT_ID — identity of the original
"_woodLink": "save::123456"     // term: TERM_WOOD_LINK     — reference to a woodId
```

The `WoodIdFinder` builds a `LinkingSet` from them (objectIdMap, linkMap, unconnected set),
`WoodResolution`/`WoodProxyResolver` resolve the references during the cast. The writer
emits the terms again. A roundtrip via `JsonParser` → `JsonObjectWriter` is lossless.

Additionally there is the **system node** `JsonTerms.TERM_WOOD_DEFINITIONS` (`_woodDefinitions`):
objects can be stored outside the tree structure in the resource/definition section. This exists
fully — the parser scans the nodes (`RootParser` → `JsonWoodProviderTinker` →
`JsonResource.getDefinitionNodes()`), and the writer collects objects referenced instead of
inline-serialized via `DefinitionsContext`/`DefinitionsContextObjectRecord`. So an object does
not have to sit in the tree to exist as a link target.

### 1.2 Editor core jsonCasted_edit (unfinished, lossy)

The state at analysis time:

| Building block | State |
|---|---|
| `EditLinkingSet` | exists, the 1:1 analogon to `LinkingSet` (objectIdMap/linkMap over `EditNodeObject`) — **dead**: `registerObject`/`registerLink` have zero call sites |
| `EditTree` | holds an `EditLinkingSet` via `getLinkingSet()`/`setLinkingSet()` — never filled |
| `JsonTreeConverter` | **discards** `_woodObjectId` and `_woodLink` on import (`isMetadataKey` filters both; only `_class` is rescued as `castName`) |
| `EditTreeWriter` | writes `_woodModel`, but no wood terms — neither woodId nor link |
| `EditNodeObject` | knows `castName` as a metadata side-channel pattern, but no `woodObjectId`, no `linkTarget` |

**Consequence**: an object linked N times appears in the editor as the original plus N empty
`{}` nodes. Saving (`JackMainActions.saveActiveFile` → `EditTreeWriter.toJsonFile`) loses the
links permanently. That is a data-loss bug existing today, independent of the object pane.

Architecturally important: `JsonTreeConverter` builds the tree **before** the `EditTree`
exists (comment in the `EditTree` constructor). Link registration therefore cannot write into
the EditTree during conversion — the already existing `setLinkingSet` setter is exactly the
intended hand-over point for it.

---

## 2. Target state

1. The editor knows object identity: `EditNodeObject` carries its woodId and reference nodes
   carry their link target. Import and export are lossless; undo/redo and clipboard keep the
   link structure.
2. The object pane shows a model view for the selected object: header row with the JSON type,
   one row per field (child node) — and for a parsed object the declared fields the JSON does
   not yet carry as empty rows (the edit creates the child node). For object fields a combo box
   offers only the matching object instances from the already parsed JSON — for interface types
   the set of implementing object types, which is only an additional filter check.
3. Both panes (Attributes and Object) are sandbox views: they allow changes where it makes sense
   (value column inline, collection/primitive list editor, detail dialog) but never write them
   back into the EditNode — independent of the parse mode (soft/hard) of the tree (details in
   chapter 5.1). Four exceptions: the rename of the "name" row in the attributes pane goes
   through as a command in the tree in soft mode (in hard mode a combo box of the permissible
   names edits it), primitive values go through in both modes — primitives are always
   form-conformant —, the jsonField row of the attributes pane becomes a combo box of the
   fields of the parent type when the parent object is parsed (a selection rebinds the field in
   both modes), and the inline edit of a missing field row in the object pane creates the child
   node as a command.

---

## 3. Phase A: Wood links in the editor core

### A1 — `EditNodeObject` gets woodId and link target

Symmetric to the proven `castName` pattern (metadata as a field, not as a child node):

```java
// EditNodeObject (new)
private String woodObjectId;   // identity of the original (from _woodObjectId), null = unlinked
private String linkTarget;     // "provider::id" (from _woodLink), null = no reference node

public String getWoodObjectId();
public void setWoodObjectId(String woodObjectId);   // registers/unregisters with the EditTree linking set
public String getLinkTarget();
public void setLinkTarget(String linkTarget);
public boolean isLinkReference();                   // linkTarget != null
```

Accompanying work:

- `getAttributes()`: additional entries `"|woodId"` and `"|linkTarget"` — the prefix `|`
  already marks read-only display rows in the attributes pane (like `"|cast name"`). Both
  values are thus visible without UI work.
- `setAttributes(...)`: symmetric (so `SetValueCommand`-like paths work).
- `deepCopy(...)`: copy `woodObjectId` and `linkTarget` along. **Discussion point**:
  a copy of the original initially keeps the same identity — two nodes with the same woodId
  are distinguishable afterwards but not yet unique. Variant: `regenerateEditId == true` also
  creates a new woodObjectId. Recommendation for phase A: copy the identity and mark the
  conflict case as WARNING via A5; the real behavior belongs to the selection semantics
  (chapter 6).
- `computeHash()` and range logic unchanged — the fields are pure metadata and influence
  no parsing.
- A reference node (`isLinkReference()`) has no child nodes by definition; `canBeParentOf*()`
  returns `false` for it, so no fields can be hung under a reference.

**Extension of `EditLinkingSet`: reverse index.** In addition to the existing
objectIdMap/linkMap, the set maintains a reverse index:

```java
// EditLinkingSet (new)
private final Map<String, List<EditNodeObject>> referencesByTarget; // woodId -> reference stubs

public List<EditNodeObject> getReferencesTo(String woodObjectId);   // never null, maybe empty
```

Maintained automatically in `registerLink`/`removeLink`/`removeObject` (the latter also removes
the entry of the target together with its reference list — object finally gone, pointers with
it). This turns the UI fan-out of the symlink display (chapter 6.4) from filtering the whole
linkMap into a single map lookup; the same method serves the validator (A5, "floating object
without references") and the export (A3, "referenced yes/no"). The loop over references remains
pure display domain; commands and undo stay single hits.

### A2 — Import: `JsonTreeConverter` registers links

`convertJsonNodeToEditNode` handles the two terms like `TERM_CLASS` today:

```
TERM_WOOD_OBJECT_ID -> node.setWoodObjectId(value), linkingSet.registerObject(id, node)
TERM_WOOD_LINK      -> node.setLinkTarget(value),    linkingSet.registerLink(link, node)
```

Since the converter runs before the `EditTree`, it builds an `EditLinkingSet` itself and hands
it to the `EditTree` after building the tree (already existing setter):

```java
// new signature (forward-compatible, overloadable)
public static EditNodeAbstract importFromJsonNode(JsonNode jsonNode, String rootName,
        EditTimes weightMonitor, EditLinkingSet linkingSet) throws JsonParseException
```

`EditTree` takes over the set in the constructor resp. right after via `setLinkingSet`.
The `providerName` of the set comes from the topmost `_woodProviders` entry resp. the file
context; fallback: empty set (unlinked files behave as today).

Edge cases:

- `_woodLink` target does not exist in the same file (cross-provider reference):
  register anyway; evaluation is done by A5.
- Link nodes that appear in the JSON before their original: order does not matter, since the
  maps are only evaluated after the complete tree is built.

**System node import**: objects under `_woodDefinitions` are by definition no tree nodes. They
are created as `EditNodeObject` (complete, with all fields and `woodObjectId`), registered in
the `EditLinkingSet` — but **not** hung into the visible tree as a child. The linking set is
thus not only a registry but a holding area: such an object exists editor-side outside the tree
and remains referenceable via its woodId.

### A3 — Export: `EditTreeWriter` emits the terms

Analogous to `writeWoodModel`:

- `writeObject(EditNodeObject obj, ...)`: if `obj.getWoodObjectId()` is present, it is written as
  the **first** member `"_woodObjectId": "..."` (align the order with the expectation of the
  parser/`WoodIdFinder` — check before implementation how the writer in jsonCasted holds the
  position).
- Reference nodes (`isLinkReference()`): write only `"_woodLink": "..."`, no fields — that is
  the serialized form of a reference. The node has no children anyway (see A1).
- **System node export**: objects held by the `EditLinkingSet` but not hanging in the tree
  (deleted per A4, or imported from `_woodDefinitions`) that are still referenced
  (`!getReferencesTo(woodId).isEmpty()`) are written by the writer into the `_woodDefinitions`
  section of the resource — not as tree nodes. Referenced but no-longer-in-tree objects are thus
  not lost. No-longer-referenced floating objects are omitted on export (otherwise the file
  fills with zombies).

### A4 — Commands, undo/redo, clipboard

**Deletion is a tree operation, not an identity operation.** If a user deletes an original with
`woodObjectId`, the node is only removed from the tree structure — the `EditLinkingSet` keeps a
strong reference to the `EditNodeObject` (with the complete subtree, the GC cannot collect
anything). The object thus hangs "in the air": gone from the tree's view, still present and
intact from the view of all `_woodLink` references. We do not have to destroy any references
while editing.

For this to work:

- `EditNodeAbstract.removeChild`/`sayOnRemoved` chains must **not** un-data the removed nodes
  (check the `onChildObjectDataRemoved` hooks: they are meant for tearing down object data, not
  for moving into the linking set). If needed, `DeleteNodeCommand` removes the child reference
  for woodId original nodes without teardown callbacks.
- `DeleteNodeCommand` for a floating object finally (second delete on the object held in the
  linking set): only then `removeObject` from the linking set. That later needs a UI view on
  the holding area (see chapter 6).
- `AddNodeCommand`/`PasteFromStash`: register newly inserted nodes with woodId or linkTarget
  (`registerObject`/`registerLink`).
- Undo/redo: deleting from the tree turns the object into a floating object, undo re-hangs it —
  registration stays continuously in the linking set, only the tree membership is rolled back.
  That is uncritical because the linking set is the stable holder and the tree only one view.
- `CopyToStashCommand`: copying reference nodes is unproblematic (the target keeps pointing to
  the same original); original copy see A1.

### A5 — Validation: `DanglingLinkValidator`

New contributor in `de.jare.jsoncasted.editor.core.validation`, attached via the existing
`ValidatorRegistry`/`EditValidationRunner` infrastructure, precedent
`EditNodeRequiredFieldsValidator`:

- Reference node whose `linkTarget` resolves **neither in the tree nor in the linking set** →
  **ERROR** (really dangling). A target that hangs only as a floating object in the linking set
  is **ok** — that is exactly what the holding area is for.
- Two nodes with the same woodObjectId (after copying an original) → **WARNING** with both
  paths.
- Floating object in the linking set that no reference points to anymore
  (`getReferencesTo(woodId).isEmpty()`) → **INFO/hint** (candidate for cleanup; the export omits
  it anyway).

### A6 — Tests (jsonCasted_edit, `test/de/jare/jsoncasted/editor/`)

1. **Roundtrip**: JSON with one original and N=3 `_woodLink` references → import → export →
   byte-exact comparison of the wood terms (original id stays, all links stay).
2. **Converter**: `_woodObjectId`/`_woodLink` land as fields on the right `EditNodeObject`,
   linking set contains both maps correctly; reverse index consistent with linkMap (every
   registered reference appears under its target, `removeObject` clears the entry).
3. **Commands**: delete an original from the tree while N references exist → references stay
   intact, object hangs in the linking set, export writes it to `_woodDefinitions`; undo hangs
   it back into the tree.
4. **deepCopy**: woodObjectId/linkTarget are transported.
5. **System nodes**: JSON with an object in `_woodDefinitions` → import registers it in the
   linking set without a tree position → export writes it back into the section.

---

## 4. Phase B: Object pane

*Originally planned and built as the fields pane; renamed because the pane shows the object with
its fields — classes, tab label and docs have followed the name ever since.*

### B1 — `JsonJackObjectTableModel` (new, `de.jare.tree.ui`)

Direct analogon to `JsonJackAttrTableModel`, implements `TreeFocusListener`, registered via
`jackmaster.addSelectionListener(...)`:

```
onNodeSelected(node)
  -> determine EditNode (userObject of the DefaultMutableTreeNode)
  -> if it is an EditNodeProperty (field): show the parent object (EditNodeAbstract.getParent()),
     the selected field becomes the focus row
  -> if it is an EditNodeObject: show this object
  -> rows: [header "jsonType" = getJsonType()?.getTypeName() or the jsonType attribute]
             [per child node: name = child.getName(),
                             value = child.getValue() (primitive)
                                    or object name + type (object child)]
```

The focus row is looked up via the `getEditId()` of the child node (not via the name — with
arrays/`EditNodePropertyArr` names are ambiguous), then `setSelectionInterval(row, row)` +
`scrollRectToVisible(...)`.

### B2 — Combo box population, three levels by parsability

| State of the field | Source | Combo box content |
|---|---|---|
| cleanly parsed (`EditNodeProperty.getJsonField() != null`), field type object | `JsonFieldDescriptor.getTypeName()` + `getCollectionType()` | all object instances from the parsed JSON whose type matches |
| interface type as field type | `JsonTypeDescriptor.getImplementors()`/`containsSuper()` | all instances of implementing types — additional check of the same filter |
| not parsed, node type primitive | `EditNodeProperty.getType()` (`JsonNodeType`) | primitive alternatives (STRING, NUMBER, LONG, BOOLEAN, NULL) |
| not parsed, node type OBJECT | — | empty/disabled |

Filter basis for the object instances: a walk over the active `EditTree` over all
`EditNodeObject` with resolved `getJsonType()` — **plus** the entries of the objectIdMap of the
linking set (phase A): an object deleted from the tree but still referenced remains selectable,
just like an object from `_woodDefinitions`. Instances with a woodId are shown preferentially,
since only they are real link targets. The combo box exclusively chooses between objects.

### B3 — Combo box cell editor (new, reusable)

`JsonJackAttrTableModel` already has the model side (`isComboBoxCell`, `getComboBoxValues`) —
only no cell editor for it is installed in `WoodWindow`; the methods are currently dead. New
editor (~50 lines):

```java
public class JsonJackComboBoxCellEditor extends AbstractCellEditor implements TableCellEditor {
    // getTableCellEditorComponent: delegates to model.isComboBoxCell(row, col),
    // builds JComboBox(model.getComboBoxValues(row)), otherwise DefaultTextField
}
```

`installComboBoxEditor` in `WoodWindow` for both tables — this also retrofits the attributes pane.

### B4 — Asynchronous refresh on type resolution

The field description arrives asynchronously: `setJsonField` fires
`EditTree.notifyTypeDescriptorChanged` and `propagateElementTypeToChildren`. The object model
must react to this and update the visible rows, otherwise empty combo boxes stand there although
the model has long known the answer. The same refresh hook is a latent bugfix for the
`JsonJackAttrTableModel` (so far it refreshes only on `onNodeSelected`).

### B5 — Integration into `WoodWindow`

- Constant `TAB_FIELDS = "Object"` (constant name historical, label "Object");
  `bottomTabs.addTab(TAB_FIELDS, new JsonJackObjectPane(jackmaster, this))`
  next to `TAB_ATTRIBUTES`.
- Pane analogous to the attributes pane: build model, `jackmaster.addSelectionListener(...)`,
  JTable with `EditStatusCellRenderer`, combo box editor from B3.
- Keep the model as a **field** in `WoodWindow`: the master control's orator only weakly
  references listeners, the GC deregisters them otherwise silently (same trap as commit
  9de659e — fixed there for parse listeners).
- Feedback-loop protection: the table is a pure listener. If a row click should later steer the
  tree, the `trigger` parameter on the orator is the loop protection — already existing, do not
  rebuild.

---

## 5. Selection and focus semantics

- Click on an object in the tree → object pane shows this object (jsonType + all fields, plus the
  missing declared ones as empty rows).
- Click on a field (property) in the tree → object pane shows the **parent object**, the row of
  the clicked field gets the focus (selection + scroll).
- The field focus is also kept when switching between the Attributes/Object tabs (the model keeps
  its state, a tab switch does not rebuild the table).

### 5.1 Sandbox semantics of the panes

Both panes accept changes — value column inline, collection/primitive list editor, detail
dialog — but never write them back into the EditNode. Thus pane edits trigger no parse in any
parse mode (SOFT: the background parser sleeps, HARD: no synchronous run, no validation status
change).

- **Storage location**: `JsonJackObjectTableModel` holds local overrides, keyed by the editId of
  the field (`valueOverrides`, `objectListOverrides`, `primitiveListOverrides`); the synthetic
  value row of a primitive object uses the editId of the object itself. The
  `JsonJackAttrTableModel` as before only changes the local property row.
- **Lifecycle**: overrides survive every refresh of the same object — in soft mode the
  asynchronous `onParseProblems` refresh, in hard mode the `onCommand` refresh — and are
  discarded when another object is selected or the editor changes.
- **Refresh wiring**: both panes additionally listen to the undo/redo events of their editor
  (`addUndoRedoListener`): execute, redo and undo — from the pane itself, from the tree or from
  the other pane — refresh the rows of their own `JackTreeModel` (identity comparison; a second
  editor alongside deletes nothing). The `ContentListener` path (`fireCommand`) is never wired —
  `fireCommand` has no caller, `onCommand` remains silent inheritance.
- **Display**: the value column shows the override preview (instance texts resp. values,
  comma-separated); the dialogs fill via `getCurrentObjectList()`/`getCurrentPrimitiveList()`
  from the override — a reopened editor sees the last sandbox choice. The button column
  distinguishes UX-side: "^" marks an editable row, "-" a read-only one (whose dialog opens
  read-only), "?" a descriptor row (jsonField/jsonType in the attributes pane, jsonType header
  in the object pane — its dialog shows the verbose string representation of the
  JsonField/JsonType descriptor; only enabled when the parser has resolved one, otherwise the
  button stays empty), empty remains the disabled state. The jsonType row of the attributes pane
  now shows only the bare type name — the details live behind the "?".
- **Removed write-back paths**: `applyObjectListResult`/`applyPrimitiveListResult` no longer
  create reference stubs, register nothing in the linking set and change no `JsonNodeType`. The
  whole-list reference logic remains as local display only (only the array candidate counts, as
  before).
- **Exception name (attributes pane and tree editor)**: the "name" row is an exception of the
  sandbox. A rename is executed in soft mode (and without semantics) as a `RenameNodeCommand`
  via the UndoManager and goes through in the tree — new name, different field, the type moves
  along, the soft parser follows asynchronously; undo works like the tree rename. In hard mode
  the name editor (tree editor like the name row) becomes a combo box of the permissible names:
  ALL declared fields of the owner type (constructor params and fields, supertype chain included)
  (`HardEditAdvisor.permissibleRenames`). A candidate selection also executes the rename in hard
  mode (decision 2 of the parse-modes concept — the name is model-known, the parser evaluates the
  content); free text remains refused — rejections leave a note in the fast log. A parse ERROR
  after the rename is transactional: the synchronous hard parse runs in the command
  (`notifyNodeNameChanged` → `parseNow`), an ERROR on the node or in its subtree rolls the
  rename back as undo (`JsonJackHardRenameGuard`) — the tree keeps the old name, the fast log
  explains the refusal, and the fast-log message window shows the entry. The rename parses the
  node itself, never the parent: the parent's cardinality is checked by the guard itself — a
  field name a sibling already carries is no parse verdict but an invalid object state and is
  rolled back the same way. Soft mode stays unguarded: the background parser follows
  asynchronously, its problems go into the fast log via the parse walk. The same applies to the
  jsonField combo in hard mode. An empty name is intercepted by the pane (the command check
  exists but is not enforced by the HistoryManager). A pass-through array wrapper
  (`EditNodePropertyArr`, the anonymous "array" node) carries no own data: its `name` and
  `primValue` rows are read-only (also against direct `setValueAt` calls), a named array field
  remains renamable.
- **Exception primitive values (both panes)**: primitive values are form-conformant and are
  executed in BOTH modes as `SetNodeValueCommand` (type `SET_VALUE`) via the UndoManager: soft
  re-parses asynchronously, hard validates synchronously, the parser evaluates the content (a
  text in a number field gets marked). In the attributes pane this concerns the `primValue` of a
  property with primitive node type (STRING, NUMBER, LONG, BOOLEAN, NULL) and the `value` of a
  primitive row object (scalar array row: no children, one value); in the object pane the inline
  value of the synthetic row and the `setValueAt` path of the detail dialog. The list editors
  and object fields remain sandbox until the selection semantics. For this `EditNodeObject`
  carries a real `setValue` with parse notification — before it was a no-op, `setAttributes` also
  ran into the void because of it. After every command result the JTree additionally refreshes
  the ancestor chain (`JackTreeModel.refreshAncestorRendering`): aggregated labels (array
  previews) and their row widths follow the new content.
- **Exception field binding (jsonField, attributes pane)**: if the parent object of the selected
  field is fully parsed, its description knows all fields of the type: the `jsonField` row
  becomes editable and shows a combo box of these fields (instead of the previous descriptor
  toString the row shows the bound field name). A selection rebinds the property as a rename —
  as `RenameNodeCommand` via the UndoManager, in BOTH parse modes: the candidates come from the
  model description, so the new name is model-known and form-conformant; the parser evaluates
  the content (in hard mode synchronously — if the value does not fit the new field, the node
  gets marked, the accepted attempt; in soft mode the parser follows asynchronously). A value
  outside the candidate list, an empty choice and the pass-through array wrapper stay local
  (rejection with fast-log note); a free-text field name remains reserved for the `name` row.
  Without a parsed parent the row is read-only (no candidates, no free-text fallback).
- **Exception missing fields (object pane)**: a parsed object shows the declared fields the
  JSON does not yet carry as empty rows below the existing ones — the proposals come from
  `HardEditAdvisor.permissibleChildren` (the same source as the add menu of hard mode: scalars
  typed, references with prepared value objects, collections as array properties). An inline
  edit of a scalar empty row creates the child node — as an undoable `AddNodeCommand` with the
  typed value; the parser evaluates the content like with every add. Reference and array fields
  stay read-only (their add runs via the menu), an empty keystroke and the local-only model
  without UndoManager stay in the pane. After the add the empty row disappears: the field is
  now present.

---

## 6. Open points / deliberately deferred

1. **Selection semantics of the combo box** (the "talk later" point): selecting an object sets
   the field to a **link reference** (the child node becomes a reference node with `linkTarget`,
   the export writes `_woodLink`) instead of a copy — once the selection semantics stand. The
   earlier write-through of the panes (stub creation and linking-set registration in
   `applyObjectListResult`, `setType` mirroring, primitive row replacement) was removed with
   the sandbox semantics (chapter 5.1); the choice now only lands locally. A later write-back
   belongs in its own command (`SetFieldLinkCommand`), so undo works. Clarification questions:
   references to objects with or without woodId? Is a woodId automatically assigned to the
   original when setting?
2. **woodId generation**: where do ids for newly created objects come from? Candidate is the
   existing `IdGenerator`; the scope of validity has since been decided (project-view.md
   section 7, strategy B): woodIds are **bundle-scoped**, drawing fresh identities is the
   rerollID tool's job — the question editor-local vs. provider-global is thus clarified, only
   the moment of setting remains open with the selection semantics.
3. **UI view on the holding area**: floating objects in the linking set are invisible as long as
   no node points to them. For the final deletion and cleanup a view is needed (e.g. a section
   in the object pane or its own tree section). Design open.
4. **Renderer**: display of reference nodes in the tree (icon/tooltip "ref: name"). Extend
   assets in `assets/icons/`. Two variants with different UI effort:
   - **Stub display** (standard in the concept): the Swing tree is a second materialization of
     the EditNode tree (`JackTreeModel.buildSubtree`, userObject = EditNode); updates run
     position-locally via `JackEditTree` → `findNodeByIdAndRange` →
     `buildSubtreeStructureChanged` (`nodeStructureChanged`). Since every reference stub is its
     own EditNodeObject with its own editId at its own position, the 1:1 position mapping is
     preserved — an edit on the original only informs the original position, no fan-out
     mechanics needed.
   - **Symlink display** (dereferenced when drawing via `findLinkTarget`): then N UI positions
     depend on a foreign position, the position-local events do not reach them. Fan-out needed:
     after an edit on the original `linkingSet.getReferencesTo(woodId)` (reverse index, A1 — one
     lookup instead of filtering), per reference `findNodeById(ref.getEditId())` +
     `nodeChanged(uiNode)`. Read-only — expandable dereferenced children would be copy
     synchronization again.
5. **Multi-tab**: `EditLinkingSet` is per `EditTree` — cross-tab references are deliberately out
   of scope; the validator reports them as ERROR.
6. **Enum fields**: `JsonTypeDescriptor.getPermittedValues()` delivers ready-made selection lists —
   freely expandable once the selection semantics stand.
7. **Model view without instance**: show model fields of the type without a child node as
   "missing" rows. The door is open, not part of this concept.

---

## 7. Effort and order

| Phase | Content | Estimate |
|---|---|---|
| A1–A3 | woodId/linkTarget, import, export | 1–2 days |
| A4–A5 | commands/undo, validator | 1 day |
| A6 | tests | 0.5–1 day |
| B1–B5 | object pane (originally fields pane) incl. editor + refresh hook | 1 day |

Order mandatory A before B: without link-carrier capability the combo box can only deliver
levels 2/3 (primitive fallbacks) and the editor keeps losing links. Within phase A, A2+A3 are
the critical path (they close the data-loss bug), A4/A5 are hardening.

---

## 8. Risks

- **Signature change of `importFromJsonNode`**: callers are `EditTree` and `JackMainActions` —
  manageable, but a breaking change within the ecosystem. Safeguard via an overloaded method
  with a default linking set.
- **Parser expectation on member order**: before A3 clarify where `_woodObjectId` must stand in
  the output so the roundtrip is guaranteed (test A6/1 covers it).
- **Undo consistency**: registration hooks in commands must work cleanly in both directions
  (execute/undo) — otherwise map drift. Test A6/3 covers it.
- **Removal callbacks**: `removeChild`/`sayOnRemoved`/`onChildObjectDataRemoved` are built for
  teardown. When detaching a woodId original from the tree they must not touch the payload,
  otherwise the floating object in the linking set loses its content. Test A6/3 covers it.
- **Export garbage**: floating objects that no reference points to must be omitted on export —
  otherwise the file collects zombies from every delete+undo.
- **Copy conflict**: two nodes with the same woodId after copy — deliberately only WARNING (A5),
  finality comes with the selection semantics.

---

## 9. Implementation notes (deviations from the concept)

During implementation, four points simplified or moved compared to the original text:

1. **woodObjectId = objektId.** `EditNodeObject` already carries an unused `objektId` field, and
   `EditLinkingSet` already registers by it — instead of a second field, exactly this one is
   filled and displayed (the `objektId` attribute row already exists in the attributes pane).
2. **`_woodDefinitions` stays visible.** The converter hangs definition objects into the tree as
   a normal array node (today's behavior), instead of holding them invisibly in the linking set.
   "Floating object" is thus only what was detached from the tree at runtime; the export writes
   exactly these back to `_woodDefinitions`, the re-import shows them as tree nodes again.
   Roundtrip-stable and honest.
3. **Zombie rule tightened.** Definition entries are only written for objects that stubs still
   hanging in the exported tree point to — detached stubs in the reverse index no longer keep a
   target alive (`EditTreeWriter.isReferencedFromTree`).
4. **Undo rebinding via addChild.** The commands insert snapshot copies, not the originals. The
   maintenance of objectIdMap and the reverse index therefore hangs centrally on
   `EditTree.addChild`/`removeChild`: every inserted copy registers itself anew and thereby
   overwrites the identity-map entries; the undo of a deletion binds the identity to the
   re-inserted copy. Deleted stubs leave the reverse index, identities remain (holding area).
5. **Panes are sandboxes.** Both panes allow changes but never write them back into the EditNode
   (chapter 5.1): `JsonJackObjectTableModel.setValueAt`, `applyObjectListResult` and
   `applyPrimitiveListResult` write exclusively local overrides (by editId), the
   `JsonJackAttrTableModel` only changes the local row — exceptions (chapter 5.1): the rename of
   the "name" row as RenameNodeCommand in soft mode (attributes pane), primitive values as
   SetNodeValueCommand in both modes (both panes), the jsonField combo as RenameNodeCommand in
   both modes (attributes pane) and the creation of missing fields as AddNodeCommand (object
   pane). `JsonJackObjectTableModelNGTest` (26) and `JsonJackAttrTableModelNGTest` (19) secure
   the contract: EditNode untouched, override survives the refreshes of both parse modes, object
   switch discards, rename only in soft mode, primitive values, jsonField selection and missing
   fields in their modes from both panes.
6. **Common base class of the pane models.** The cross-cutting wiring — editor selection
   (treeModel/editTree/descriptor capture), undo/redo refresh with identity comparison of the
   own tree model, write-back readiness, `isPrimitiveType`/`asText` — lives in
   `AbstractJsonJackTableModel`; the table semantics (rows, sandbox overrides, candidates,
   write-back gates) remain per model. A tree switch reports as a hook (`onEditorTreeChanged`) —
   the object model discards its sandbox there.

Additionally in the validator environment: the `EditValidationRunner` runs only with a non-null
descriptor — wood-link diagnoses therefore only appear with a loaded model (behavior of all
validators, not specific to wood links).

The phase A tests live in jsonCasted_edit (`EditLinkingSetNGTest`, `WoodLinkImportNGTest`,
`WoodLinkRoundTripNGTest`, `WoodLinkCommandNGTest`, `WoodLinkValidatorNGTest` — suite 139 tests,
0 failures), those of phase B in WoodJsonJack (`JsonJackObjectTableModelNGTest`,
`JsonJackAttrTableModelNGTest` and the UI suites — state of the sandbox contracts: 126 tests,
0 failures).

## 10. editString: display templates as annotation (added later)

editString is implemented across all four layers (detail concept: `annotations.md`, decision 12,
jsonCasted):

- **Model (jsonCasted):** `JsonAnnotation.EDIT_STRING` ("editString"), declared on the
  `descriptType` of the self-description — so every type entry of a description file can carry
  `@editString`. `JsonTypeDescriptor.editString` is runtime storage; adoption runs via
  `JsonModelDescriptor.adoptEditStrings(raw)` from the RAW JsonNode tree (the builder is
  @-blind, decision 3 of the annotations concept).
- **Validator (jsonCasted_edit):** `EditStringAnnotationValidator` (`editstring.singleElement`)
  — `@editString` must be a single-element string array; an inline string counts as its one
  element.
- **Editor (jsonCasted_edit):** `EditStringEvaluator` — `${param}` accesses child properties
  (special names `woodId`, `jsonType`), filters `upper`, `lower`, `trim`, `substr:a:b`,
  `number:pattern`, `default:x`, escape `$${`. `displayText()` fallback chain: template → name
  field → woodId → node name. Adoption hangs in
  `JsonTreeConverter.loadDescrAndConvertRessourceToEditTree` (one raw parse serves cast and
  adoption).
- **UI (WoodJsonJack):** `JsonJackObjectTableModel` shows candidate labels (combo box,
  collection dialog: text column) and the value column of object-valued fields via
  `EditStringEvaluator.displayText`.

The tree renderer (main tree labels) keeps showing the structural name — editString initially only
applies in panes, combo boxes and dialogs.

**Addendum declaration value (annotations concept, decision 13, corrected):** annotations may
carry a value on the declaration — `profile.addAnnotation(JsonAnnotation.editString("${profile}"))`
is the model-world form of the template, spoken in the code model itself. THE FILE FORM IS ALWAYS
THE @-KEY: describe/saveAs emits value annotations as `"@name": [value]` on the type and field
entry (carrier interface JsonAnnotationCarrier, value lines = array elements, javadoc-like — @doc
may be multi-line), the annotation list of the file stays art-only. The parse mirrors it:
`JsonModelDescriptor.adoptAnnotationValues(raw)` sets the @-key values on the declarations in the
descriptor (joined line-wise, missing declaration is created) — so the value round-trips through
the description file and a regeneration no longer sweeps it away. Runtime storage is the
annotation itself (no special field on JsonTypeDescriptor), the evaluator reads
`type.getAnnotation("editString").getValue()`. The single-element validator applies to @editString,
@doc is exempt.

---

## 11. Dependencies mode: right pane as link target viewer

**Status: implemented (v1).** Internal mode name: **`Dependencies`** (`DependenciesPaneController`).
It replaces the previous "Dependents" view of the right pane (frozen own copy, see
`JackEditTreeContainer` line ~71 and `toggleLinkView`): the right tree is — apart from the diff
view — from this mode on the **source tree (theirs)** of the selected link reference.

### 11.1 Mode model

- The existing pane mode system remains: link checkbox = visibility of the right pane, diff
  checkbox = diff mode. **New:** `Dependencies` is the default mode of the visible right pane
  (instead of the frozen own copy); diff stays exclusive (existing `syncingToggles`/banner
  pattern from `JackEditTreeContainer`/`DiffViewController` is reused — while a diff is open,
  the `Dependencies` mode is paused).
- **Single click** (not double click — double click stays inline edit) on a reference stub in
  the left tree (this) selects the target in the right tree. Click on a link into **another
  file** (other) switches the right tree to its model.

### 11.2 Resolution (layer discipline: jce resolves, wjj only orchestrates UI)

1. Selected node `isLinkReference()` → `getLinkTarget()` (normalized on import, `this::`/`self::`
   resolved against the provider).
2. First tree-local: `leftTree.getLinkingSet().findLinkTarget(link)` (O(1)).
3. Otherwise cross-provider: `WoodWindow.getEditBundle().resolveLink(link)` — returns the node in
   the SHARED tree of the provider (purely edit-layer since the layer-1 drop; test:
   `EditBundleNGTest.crossTabLinkResolutionFindsTheSharedNode`).
4. Single-file fallback (no bundle): `EditTree.getProvidersNode()` (synonym→filename) → open the
   target file on demand, resolve tree-locally there.

### 11.3 Right-pane behavior

- **Target in the same tree** (this::/self::/same provider): no model swap — only
  `setSelectionPath` + `scrollPathToVisible` + short highlight in the right tree. Cheap path,
  no rebuild.
- **Target in another tree:** `rightTree.getTree().setModel(new JackTreeModel(targetTree))` —
  the same save/restore pattern as `DiffViewController` (`savedRightModel`); the right tree is
  read-only anyway. Then select target + scroll + highlight.
- **Observe cost/flicker first:** model swap on every click can flicker with large trees. Hence
  a **2-second wait buffer (debounce, configurable)** between the last selection in the left tree
  and the sync of the right pane; rapid click sequences do not thrash the right pane. Whether
  the buffer is needed is measured on large files (benchmark probe analogous to the id-index
  point in model-editor.md §5), not optimized in advance.
- **Back/history:** small stack per container (direction `SelectionStackManager`) for "back to
  own file". Selection is not a command — undo and the change journal remain untouched.

### 11.4 Dangling links — no flicker

`resolve` → null (dangling): the right pane **keeps its selection** (deselect nothing, rebuild
nothing). The message "unresolved: `dep::5`" goes into a **status label** (in the pane
header/banner area), not into the tree. Lowest priority, purely informational — the validator
already reports `woodlink.dangling` domain-wise.

### 11.5 Glass pane with connection lines (overlay)

On top of the split pane lies a transparent overlay layer (glass pane/JLayer over
`JackEditTreeContainer`) that in `Dependencies` mode renders **delicate lines between the nodes
left and right**: from the `getPathBounds` of the stub node in the left tree to the
`getPathBounds` of the target node in the right tree (coordinates each in pane-local coordinates,
repaint on scroll/selection/resize/divider drag). Subtle alpha lines, only visible when the mode
is active AND both ends are visible; hidden in diff mode and on non-link selection.
**Implemented:** repaint triggers in `JackEditTreeContainer.hookOverlayRepaint()` —
viewport-change listeners of both trees (scroll), TreeExpansionListener (expand/collapse),
divider property change as well as resize of the layered pane; the endpoints are only computed
at paint time (`linkLineEndpoints`), so the repaint trigger suffices.

### 11.6 Tests

`DependenciesPaneControllerNGTest` (5/5): same-file link selects the target without model
rebuild (after the first swap the model instance is reused); cross-file link (`dep::5`) switches
the right model to B's tree and selects the target node, `back()` restores the previous model;
dangling → selection on the right stays, status label "unresolved: …"; debounce+flush; link
checkbox switches the mode. Tests use `setSyncDelayMs(60_000)` + `flush()` (deterministic, no
EDT timer race). **Further implementation deviations from the concept:** (a) no separate short
highlight in the right tree (§11.3) — selection + scroll + overlay connection line (§11.5) take
over the visual feedback; (b) the parse `linkMap` is NOT taken over during translation
(WoodIdFinder maps the link key to the stub itself, not the target — the edit `linkMap` is built
correctly on its own by the walk via `registerLinkReference` + `resolveLinkTargets`; see
`JsonTreeConverter.translateParseLinkingSet`).

---

## 12. Link leaf compaction in the Swing tree (feature/link-leaf-compact)

**Rule:** a link reference stub (`EditNodeObject` with `linkTarget`) hanging directly under a
property row (`Object → Property → link Object`) gets **no own Swing row**. The property row
renders the link inline on the right as `= <target text> → syn::id` in the link color
(`fore.link`, last priority after ERROR/WARNING/diff special). Only the Swing presentation
compacts — the `EditTree` stays untouched (the stub remains a child of the property, model
invariant preserved). Array items are **never** compacted.

**Distinguishing array link vs. array item (structure, not heuristic):** the type of a property
always comes from the JSON value node (`JsonTreeConverter` line ~673: `editNode.setType(
jsonNode.getType())`); the model does **not** re-type properties (it only binds validation/
editString). From this follows:

- `field: <"syn::id">` (diamond, whole array linked): the value node is the stub **object** node
  (`WoodIdParser` builds `objectNode` with `_woodLink`) → property type **OBJECT** → the stub is
  compacted like every object link; the field row shows `= Array → syn::id` (target text see
  below).
- `field: [ { "_woodLink": "syn::id" } ]` (array with linked item): value node is **ARRAY** →
  property type ARRAY → items keep their rows, even with only one element.

Deliberately **no** `childCount==1` or parser-flag heuristic: both would be symptom doctoring; the
JSON structure already carries the difference into the EditTree. A 1-element array with a linked
item is thus unambiguously an array (item row stays), never a whole-array link.

**Target text before the arrow** (`JsonJackTreeCellRenderer.targetDisplayText`): exactly the chain
of the resource row — `@editString` template of the target type → `name` child property → stub
name (`Object`); **no woodId fallback** (an id is not a display text). If the resolved target is
an ARRAY property (e.g. `<"232">[...]`), the target text is `Array`. Unresolvable → `Object`.
Resolution: tree-local via `linkingSet.findLinkTarget`, cross-file via `CROSS_LINK_RESOLVER`
(session bundle, wired from `EditBundle::resolveLink`).

**Anchor mapping:** `JackTreeModel.swingAnchorOf` maps a hidden link leaf onto the Swing row of
the parent property (deps lines, validation markers, selection sync land on the field row);
`resolveChildIndex` counts only visible children. Link stubs **in** arrays keep their own rows and
render `name <target text> → syn::id`.

**Implemented in:** `JackTreeModel.isHiddenLinkLeaf` (both `buildSubtree` overloads filter),
`JsonJackTreeCellRenderer.linkTargetOfPropertyRow` + `targetDisplayText`, `JackEditTree` (repaint
of the parent row on hidden leaf), `DependenciesPaneController.selectedLinkStub` (scans property
rows). **Tests:** `LinkLeafCompactNGTest` (13/13): compaction, array items stay rows, whole-array
diamond shows `Array → …`, target text without woodId fallback, ERROR overrides link color,
anchor mapping, `resolveChildIndex`.
