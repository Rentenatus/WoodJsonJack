# UI Integration: On-the-Fly Type Parser

**Audience**: UI developers integrating the On-the-Fly Type Parser into the user interface
**Status**: Plan created — ready for step-by-step implementation
**Dependencies**: `EditTree`, `TypeParserService`, `ParseState`, `EditStatus`, `JsonModelDescriptor`
**Core library**: `D:\\git_jsonCasted_edit` (editor core) and `D:\\git_jsonCasted` (model/parser)
**Target project**: `D:\\git_WoodJsonJack` (Swing UI "WoodJsonJack")

---

## Table of Contents

1. [Introduction](#1-introduction)
2. [Basics: What the Parser Offers](#2-basics-what-the-parser-offers)
3. [UI Integration: API Reference](#3-ui-integration-api-reference)
4. [Usage Scenarios](#4-usage-scenarios)
5. [Best Practices](#5-best-practices)
6. [Error Handling](#6-error-handling)
7. [Example Implementation](#7-example-implementation)
8. [Appendix: ParseState and EditStatus](#8-appendix-parsestate-and-editstatus)
9. [API Corrections vs. the Original Documentation](#9-api-corrections-vs-the-original-documentation)
10. [Integration Plan for WoodJsonJack](#10-integration-plan-for-woodjsonjack)
11. [Phase Status](#11-phase-status)

---

## 1. Introduction

The **On-the-Fly Type Parser** enables automatic, incremental type parsing for `EditTree` structures while editing. This guide explains how a UI can use this functionality to:

- display type information automatically
- visualize parse progress
- communicate errors and warnings to the user
- keep the UI responsive

---

## 2. Basics: What the Parser Offers

### 2.1 Core Components

| Component | Responsibility |
|-----------|----------------|
| `TypeParserService` | background service that parses nodes |
| `ParseState` | parse state per node (NONE, EDITED, PENDING, DONE) |
| `EditStatus` | validation status (STATELESS, OKAY, WARNING, ERROR) |
| `EditTree` | holds parser service, queue, and listeners |

### 2.2 Automatic Functions

The parser **runs automatically** when:
- a `JsonModelDescriptor` is set via `setJsonModelDescriptor()`
- a node is changed (name, value, children)
- a `TypeParserService` is set manually

The parser **updates automatically**:
- `ParseState` per node
- `EditStatus` and `EditMessage` based on parser results
- parent types via field-name inference (when unambiguous)

---

## 3. UI Integration: API Reference

### 3.1 EditTree Methods (for UI)

#### Lifecycle

```java
// Automatically started when model is set
editTree.setJsonModelDescriptor(modelDescriptor);

// Manual start/stop
editTree.startParserService();
editTree.stopParserService();

// Full re-parse
editTree.triggerFullReparse();

// Cleanup
editTree.close();

// Check if parser is running
boolean isRunning = editTree.isParserRunning();
```

#### Parser Service Access

```java
// Get the parser service
TypeParserService service = editTree.getParserService();

// Manual parse request
if (service != null) {
    service.requestParse(node);  // Parse single node
    service.requestFullParse();   // Parse entire tree
}
```

#### Queue Information (for debug/UI)

```java
// Get queue statistics
int queueSize = service.getQueuedTaskCount();
int activeThreads = service.getActiveThreadCount();
```

### 3.2 Querying Node States

#### ParseState (parse progress)

```java
EditNode node = ...;
ParseState state = node.getParseState();

switch (state) {
    case NONE:      // Never parsed yet
        break;
    case EDITED:   // Changed, waiting for parse
        break;
    case PENDING:  // In queue, will be parsed soon
        break;
    case DONE:     // Successfully parsed
        break;
}
```

#### EditStatus (validation)

```java
EditStatus status = node.getEditStatus();
String message = node.getEditMessage();

switch (status) {
    case STATELESS: // No status
        break;
    case OKAY:      // Type assigned successfully
        break;
    case WARNING:   // Type found, but with warning (e.g. ambiguous)
        break;
    case ERROR:     // Error during type assignment
        break;
}
```

### 3.3 Querying Type Information

#### For EditNodeObject (object nodes)

```java
if (node instanceof EditNodeObject) {
    EditNodeObject objNode = (EditNodeObject) node;
    JsonTypeDescriptor type = objNode.getJsonType();
    
    if (type != null) {
        String typeName = type.getTypeName();
        List<JsonFieldDescriptor> fields = type.getFields();
        // UI can display type info
    }
}
```

#### For EditNodeProperty (property nodes)

```java
if (node instanceof EditNodeProperty) {
    EditNodeProperty propNode = (EditNodeProperty) node;
    JsonFieldDescriptor field = propNode.getJsonField();
    
    if (field != null) {
        String fieldName = field.getFieldName();
        String fieldType = field.getTypeName();
        boolean required = field.isRequired();
        // UI can display field info
    }
}
```

---

## 4. Usage Scenarios

### 4.1 Scenario: Display type information in the tree view

**Goal**: Show a type icon or name next to each node in the tree view.

**Implementation**:

```java
public class TreeViewRenderer {
    
    public Icon getNodeIcon(EditNode node) {
        if (node instanceof EditNodeObject) {
            EditNodeObject objNode = (EditNodeObject) node;
            JsonTypeDescriptor type = objNode.getJsonType();
            
            if (type != null) {
                return getTypeIcon(type.getTypeName());
            }
        }
        return getDefaultIcon();
    }
    
    public String getNodeTooltip(EditNode node) {
        StringBuilder tooltip = new StringBuilder();
        tooltip.append("Name: ").append(node.getName()).append("\n");
        
        if (node instanceof EditNodeObject) {
            EditNodeObject objNode = (EditNodeObject) node;
            JsonTypeDescriptor type = objNode.getJsonType();
            if (type != null) {
                tooltip.append("Type: ").append(type.getTypeName()).append("\n");
            }
        }
        
        // Show ParseState
        if (node instanceof EditNodeAbstract) {
            ParseState state = ((EditNodeAbstract) node).getParseState();
            tooltip.append("Parse: ").append(state.toString()).append("\n");
        }
        
        // Show EditStatus
        EditStatus status = node.getEditStatus();
        String message = node.getEditMessage();
        if (status != EditStatus.OKAY && message != null) {
            tooltip.append("Status: ").append(status).append(" - ").append(message);
        }
        
        return tooltip.toString();
    }
}
```

### 4.2 Scenario: Visualize parse progress

**Goal**: Show the user which nodes are currently being parsed.

**Implementation**:

```java
public class ParseProgressUI {
    private final EditTree editTree;
    private final Timer progressTimer;
    
    public ParseProgressUI(EditTree editTree) {
        this.editTree = editTree;
        
        // Timer for regular updates
        progressTimer = new Timer(200, e -> updateProgressDisplay());
        progressTimer.start();
    }
    
    private void updateProgressDisplay() {
        TypeParserService service = editTree.getParserService();
        if (service == null || !service.isRunning()) {
            progressLabel.setText("Parser: Inactive");
            return;
        }
        
        int queueSize = service.getQueuedTaskCount();
        int activeThreads = service.getActiveThreadCount();
        
        progressLabel.setText(String.format(
            "Parser: %d threads, %d in queue",
            activeThreads, queueSize
        ));
    }
    
    public void shutdown() {
        progressTimer.stop();
    }
}
```

### 4.3 Scenario: Display errors and warnings

**Goal**: Show error and warning messages in the UI.

**Implementation**:

```java
public class ValidationDecorator {
    
    public Color getNodeColor(EditNode node) {
        EditStatus status = node.getEditStatus();
        
        switch (status) {
            case ERROR:
                return Color.RED;
            case WARNING:
                return Color.ORANGE;
            case OKAY:
                return Color.GREEN;
            default:
                return Color.BLACK;
        }
    }
    
    public String getStatusMessage(EditNode node) {
        String message = node.getEditMessage();
        if (message == null || message.isEmpty()) {
            return null;
        }
        return message;
    }
    
    // For tree view: mark nodes with errors
    public void decorateTreeNode(TreeNode uiNode, EditNode editNode) {
        EditStatus status = editNode.getEditStatus();
        
        switch (status) {
            case ERROR:
                uiNode.setIcon(errorIcon);
                uiNode.setForeground(Color.RED);
                break;
            case WARNING:
                uiNode.setIcon(warningIcon);
                uiNode.setForeground(Color.ORANGE);
                break;
            case OKAY:
                uiNode.setIcon(okayIcon);
                uiNode.setForeground(Color.GREEN);
                break;
            default:
                uiNode.setIcon(defaultIcon);
                uiNode.setForeground(Color.BLACK);
        }
        
        // Tooltip with ParseState and EditMessage
        String tooltip = buildTooltip(editNode);
        uiNode.setToolTipText(tooltip);
    }
    
    private String buildTooltip(EditNode node) {
        StringBuilder sb = new StringBuilder();
        
        if (node instanceof EditNodeAbstract) {
            EditNodeAbstract absNode = (EditNodeAbstract) node;
            sb.append("Parse: ").append(absNode.getParseState().getName());
        }
        
        sb.append(" | Status: ").append(node.getEditStatus().getName());
        
        String message = node.getEditMessage();
        if (message != null && !message.isEmpty()) {
            sb.append(" | ").append(message);
        }
        
        return sb.toString();
    }
}
```

### 4.4 Scenario: Load EditTree with model

**Goal**: Load a JSON document and a model, then start parsing.

**Implementation**:

```java
public class DocumentLoader {
    private EditTree editTree;
    
    public void loadDocument(File jsonFile, JsonModelDescriptor model) {
        // 1. Load JSON and create EditTree
        String jsonContent = readJsonFile(jsonFile);
        editTree = JsonParser.parseToEditTree(jsonContent);
        
        // 2. Set model (starts parser automatically)
        editTree.setJsonModelDescriptor(model);
        
        // 3. Wait until root is parsed (optional)
        waitForRootParse();
    }
    
    private void waitForRootParse() {
        EditNodeAbstract root = editTree.getRoot();
        
        // Wait at most 5 seconds
        long startTime = System.currentTimeMillis();
        while (System.currentTimeMillis() - startTime < 5000) {
            if (root.getParseState() == ParseState.DONE) {
                return; // Done
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        
        // Timeout - continue anyway
        System.out.println("Warning: Root parse timed out");
    }
    
    public void unloadDocument() {
        if (editTree != null) {
            editTree.stopParserService();
            editTree.close();
            editTree = null;
        }
    }
}
```

### 4.5 Scenario: Edit node (change name/value)

**Goal**: When the user renames a node or changes its value, parsing is triggered automatically.

**Implementation**:

```java
public class NodeEditor {
    private final EditTree editTree;
    
    public void renameNode(EditNode node, String newName) {
        // The setName() method triggers parsing automatically
        // (via listener in EditNodeAbstract/EditNodeObject/EditNodeProperty)
        node.setName(newName);
        
        // Optional: wait for parse result and update UI
        scheduleUIUpdate(node);
    }
    
    public void setNodeValue(EditNode node, String newValue) {
        if (node instanceof EditNodeProperty) {
            EditNodeProperty propNode = (EditNodeProperty) node;
            // setValue() triggers parsing automatically
            propNode.setValue(newValue);
            scheduleUIUpdate(node);
        }
    }
    
    private void scheduleUIUpdate(EditNode node) {
        // Schedule UI update after a short delay
        // (gives the parser time to process the changes)
        SwingUtilities.invokeLater(() -> {
            // Wait 200ms for parse result
            new Timer(200, e -> updateNodeDisplay(node)).setRepeats(false).start();
        });
    }
    
    private void updateNodeDisplay(EditNode node) {
        // Update UI: icon, color, tooltip
        treeView.updateNode(node);
    }
}
```

### 4.6 Scenario: Force manual re-parse

**Goal**: Let the user trigger parsing manually (e.g. after model changes).

**Implementation**:

```java
public class ManualParseAction extends AbstractAction {
    private final EditTree editTree;
    
    public ManualParseAction(EditTree editTree) {
        super("Re-parse Types");
        this.editTree = editTree;
    }
    
    @Override
    public void actionPerformed(ActionEvent e) {
        // Trigger full re-parse
        editTree.triggerFullReparse();
        
        // Inform user
        JOptionPane.showMessageDialog(
            null,
            "Re-parsing started. Check status for progress.",
            "Reparsing",
            JOptionPane.INFORMATION_MESSAGE
        );
    }
}
```

---

## 5. Best Practices

### 5.1 Thread Safety

✅ **DO**:
- Always run UI updates in SwingUtilities.invokeLater()
- Only read ParseState and EditStatus (they are written by the parser thread)
- Never modify the parse queue directly (only via EditTree methods)

❌ **DON'T**:
- Call parser methods directly from the UI thread (blocks the UI)
- Set ParseState or EditStatus directly (managed by the parser)
- Assume that parsing is finished immediately

### 5.2 Performance

✅ **DO**:
- Use hash comparison to avoid unnecessary re-rendering
- Treat ParseState.NONE and ParseState.DONE the same (both = up to date)
- Batch UI updates (e.g. every 200ms instead of on every change)

❌ **DON'T**:
- Redraw the entire tree view on every small change
- Wait for ParseState.PENDING (can lead to UI freezes)

### 5.3 User Experience

✅ **DO**:
- Visualize parse progress (queue size, active threads)
- Highlight errors and warnings clearly
- Offer tooltips with detailed information
- Communicate automatic parsing as a feature

❌ **DON'T**:
- Flood the user with parser errors
- Block the UI while parsing
- Show ParseState as primary information (the user cares about EditStatus)

### 5.4 Error Handling

✅ **DO**:
- Show EditStatus.ERROR as a red marking
- Show EditMessage in tooltips or the status bar
- Show ambiguous types (ambiguous fields) as a warning
- Show parse errors (no model) as information

❌ **DON'T**:
- Forward exceptions from the parser to the UI
- Treat parse errors as critical errors (they are normal)

---

## 6. Error Handling

### 6.1 Common Errors and Solutions

| Error | Cause | Solution |
|-------|-------|----------|
| `EditStatus.ERROR` with "Field not found" | Field does not exist in the parent type | Check model, fix field name |
| `EditStatus.WARNING` with "Type not found" | Type does not exist in the model | Check model, fix type name |
| `EditStatus.WARNING` with "ambiguous" | Field name in multiple types | Qualify field name or set type manually |
| `EditStatus.WARNING` with "No model descriptor" | JsonModelDescriptor not set | Set model before parsing |
| ParseState stays PENDING | Parser not started | Call `startParserService()` |

### 6.2 Debug Information

```java
// Debug info for a node
public String getDebugInfo(EditNode node) {
    StringBuilder sb = new StringBuilder();
    
    if (node instanceof EditNodeAbstract) {
        EditNodeAbstract absNode = (EditNodeAbstract) node;
        sb.append("ParseState: ").append(absNode.getParseState().getName());
        sb.append("\n");
        sb.append("LastHash: ").append(absNode.getLastParsedHash());
        sb.append("\n");
    }
    
    sb.append("EditStatus: ").append(node.getEditStatus().getName());
    sb.append("\n");
    sb.append("EditMessage: ").append(node.getEditMessage());
    sb.append("\n");
    
    if (node instanceof EditNodeObject) {
        EditNodeObject objNode = (EditNodeObject) node;
        JsonTypeDescriptor type = objNode.getJsonType();
        sb.append("Type: ").append(type != null ? type.getTypeName() : "null");
        sb.append("\n");
    }
    
    if (node instanceof EditNodeProperty) {
        EditNodeProperty propNode = (EditNodeProperty) node;
        JsonFieldDescriptor field = propNode.getJsonField();
        sb.append("Field: ").append(field != null ? field.getFieldName() : "null");
    }
    
    return sb.toString();
}
```

---

## 7. Example Implementation

### 7.1 Complete UI Integration (Swing)

```java
public class JsonTreeUI extends JFrame {
    private EditTree editTree;
    private JTree treeView;
    private JLabel statusLabel;
    private ParseProgressUI progressUI;
    
    public JsonTreeUI() {
        setTitle("JSON Editor with On-the-Fly Parsing");
        setSize(800, 600);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        
        // Create tree view
        treeView = new JTree();
        treeView.setCellRenderer(new TypedTreeCellRenderer());
        JScrollPane scrollPane = new JScrollPane(treeView);
        add(scrollPane, BorderLayout.CENTER);
        
        // Status bar
        statusLabel = new JLabel("Ready");
        add(statusLabel, BorderLayout.SOUTH);
        
        // Progress UI
        progressUI = new ParseProgressUI(editTree);
        
        // Menu
        JMenuBar menuBar = new JMenuBar();
        JMenu fileMenu = new JMenu("File");
        fileMenu.add(new JMenuItem(new LoadAction(this)));
        fileMenu.add(new JMenuItem(new SaveAction(this)));
        fileMenu.addSeparator();
        fileMenu.add(new JMenuItem(new ManualParseAction(editTree)));
        menuBar.add(fileMenu);
        setJMenuBar(menuBar);
        
        // Listener for node selection
        treeView.addTreeSelectionListener(e -> {
            EditNode selectedNode = getSelectedNode();
            updateStatusLabel(selectedNode);
        });
    }
    
    public void loadDocument(File jsonFile, JsonModelDescriptor model) {
        // Close old document
        if (editTree != null) {
            editTree.close();
        }
        
        // Load new document
        editTree = JsonParser.parseToEditTree(jsonFile);
        
        // Set model (starts parser automatically)
        editTree.setJsonModelDescriptor(model);
        
        // Update progress UI
        progressUI.setEditTree(editTree);
        
        // Update tree view
        updateTreeView();
        
        // Update status
        statusLabel.setText("Document loaded, parsing...");
    }
    
    private void updateTreeView() {
        if (editTree == null) return;
        
        EditNodeAbstract root = editTree.getRoot();
        TreeNode rootTreeNode = createTreeNode(root);
        DefaultTreeModel treeModel = new DefaultTreeModel(rootTreeNode);
        treeView.setModel(treeModel);
    }
    
    private TreeNode createTreeNode(EditNode editNode) {
        DefaultMutableTreeNode treeNode = new DefaultMutableTreeNode(editNode);
        
        for (int i = 0; i < editNode.getChildCount(); i++) {
            EditNode child = editNode.getChildAt(i);
            treeNode.add(createTreeNode(child));
        }
        
        return treeNode;
    }
    
    private void updateStatusLabel(EditNode node) {
        if (node == null) {
            statusLabel.setText("No node selected");
            return;
        }
        
        StringBuilder sb = new StringBuilder();
        sb.append("Node: ").append(node.getName());
        
        if (node instanceof EditNodeAbstract) {
            EditNodeAbstract absNode = (EditNodeAbstract) node;
            sb.append(" | Parse: ").append(absNode.getParseState().getName());
        }
        
        sb.append(" | Status: ").append(node.getEditStatus().getName());
        
        String message = node.getEditMessage();
        if (message != null && !message.isEmpty()) {
            sb.append(" | ").append(message);
        }
        
        statusLabel.setText(sb.toString());
    }
    
    public void unloadDocument() {
        if (editTree != null) {
            editTree.close();
            editTree = null;
        }
        treeView.setModel(null);
        statusLabel.setText("Ready");
    }
    
    @Override
    public void dispose() {
        progressUI.shutdown();
        if (editTree != null) {
            editTree.close();
        }
        super.dispose();
    }
    
    // Cell renderer with type information
    private static class TypedTreeCellRenderer extends DefaultTreeCellRenderer {
        private final Icon objectIcon = loadIcon("object.png");
        private final Icon propertyIcon = loadIcon("property.png");
        private final Icon arrayIcon = loadIcon("array.png");
        private final Icon errorIcon = loadIcon("error.png");
        private final Icon warningIcon = loadIcon("warning.png");
        
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value,
                boolean selected, boolean expanded, boolean leaf, int row, boolean hasFocus) {
            
            super.getTreeCellRendererComponent(tree, value, selected, expanded, 
                    leaf, row, hasFocus);
            
            if (value instanceof DefaultMutableTreeNode) {
                DefaultMutableTreeNode treeNode = (DefaultMutableTreeNode) value;
                Object userObject = treeNode.getUserObject();
                
                if (userObject instanceof EditNode) {
                    EditNode editNode = (EditNode) userObject;
                    decorateNode(this, editNode);
                }
            }
            
            return this;
        }
        
        private void decorateNode(DefaultTreeCellRenderer renderer, EditNode node) {
            // Icon based on type
            if (node instanceof EditNodeObject) {
                renderer.setIcon(objectIcon);
            } else if (node instanceof EditNodeProperty) {
                EditNodeProperty prop = (EditNodeProperty) node;
                if (prop.getType() == JsonNodeType.ARRAY) {
                    renderer.setIcon(arrayIcon);
                } else {
                    renderer.setIcon(propertyIcon);
                }
            }
            
            // Color based on status
            EditStatus status = node.getEditStatus();
            switch (status) {
                case ERROR:
                    renderer.setForeground(Color.RED);
                    renderer.setIcon(errorIcon);
                    break;
                case WARNING:
                    renderer.setForeground(Color.ORANGE);
                    renderer.setIcon(warningIcon);
                    break;
                case OKAY:
                    renderer.setForeground(new Color(0, 100, 0));
                    break;
                default:
                    renderer.setForeground(Color.BLACK);
            }
            
            // Tooltip
            StringBuilder tooltip = new StringBuilder();
            tooltip.append("<html>");
            tooltip.append("<b>").append(node.getName()).append("</b><br>");
            
            if (node instanceof EditNodeAbstract) {
                EditNodeAbstract absNode = (EditNodeAbstract) node;
                tooltip.append("Parse: ").append(absNode.getParseState().getName());
                tooltip.append("<br>");
            }
            
            tooltip.append("Status: ").append(status.getName());
            String message = node.getEditMessage();
            if (message != null && !message.isEmpty()) {
                tooltip.append(" - ").append(escapeHtml(message));
            }
            tooltip.append("</html>");
            
            renderer.setToolTipText(tooltip.toString());
        }
        
        private String escapeHtml(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
```

---

## 8. Appendix: ParseState and EditStatus

### 8.1 ParseState

| State | Meaning | UI Recommendation |
|-------|---------|-------------------|
| `NONE` | Never parsed | Display normally |
| `EDITED` | Changed, waiting for parse | maybe gray background color |
| `PENDING` | In queue, being parsed | maybe animation indicator |
| `DONE` | Successfully parsed | Display normally |

### 8.2 EditStatus

| Status | Meaning | UI Recommendation |
|--------|---------|-------------------|
| `STATELESS` | No status | Display normally |
| `OKAY` | Type assigned successfully | Show green |
| `WARNING` | Type with warning (e.g. ambiguous) | Show orange/yellow |
| `ERROR` | Error during type assignment | Show red |

### 8.3 Type Information

| Node type | Type information | UI display |
|-----------|------------------|------------|
| `EditNodeObject` | `JsonTypeDescriptor` | type name, fields |
| `EditNodeProperty` | `JsonFieldDescriptor` | field name, field type, required |
| `EditNodePropertyArr` | `JsonFieldDescriptor` | field name, array type |

---

## Summary

The UI integration of the On-the-Fly Parser requires:

1. **Observe ParseState and EditStatus** for progress and validation
2. **Display type information** (JsonTypeDescriptor, JsonFieldDescriptor)
3. **Visualize errors and warnings** for a better user experience
4. **Manage the parser lifecycle** (start/stop on document switch)
5. **Batch UI updates** for performance

The integration is **simple** because the parser automatically:
- starts when a model is set
- parses nodes when they change
- infers parent types when field names are unambiguous
- works thread-safely

The UI only needs to **observe states** and **display information**. No complex logic is required.

---

## 9. API Corrections vs. the Original Documentation

During the analysis of the actual implementation (`D:\\git_jsonCasted_edit` and `D:\\git_jsonCasted`)
the following deviations between this document and the code were found.

### 9.1 `JsonParser.parseToEditTree` does not exist

**Document** (sections 4.4, 7.1): uses `JsonParser.parseToEditTree(jsonContent)` resp.
`JsonParser.parseToEditTree(jsonFile)`.

**Actually**: neither the class `JsonParser` (as editor entry point) nor the method
`parseToEditTree` exists in the editor core. The correct entry point is:

```java
// Correct: create EditTree from file
import de.jare.jsoncasted.editor.core.JsonTreeConverter;

EditTree tree = JsonTreeConverter.fromJsonFile(file);
// or
EditTree tree = JsonTreeConverter.fromJsonString(jsonString, rootName);
```

`JsonTreeConverter` internally uses `JsonParserService.parse(file, JsonDebugLevel.SIMPLE)`
from `de.jare.jsoncasted.io.parserservice` and converts the `JsonResource` into an
`EditTree`. The class `JsonParser` does exist in `de.jare.jsoncasted.io`, but it is
a generic parser returning `WoodResolution`/`JsonItem` — not an `EditTree`.

### 9.2 `getParseState()` is on `EditNodeAbstract`, not on `EditNode`

**Document** (section 3.2): calls `node.getParseState()` on a variable of type `EditNode`.

**Actually**: `EditNode` is a `sealed interface`. `getParseState()` is **not**
declared there — it only exists on `EditNodeAbstract` (the abstract base class).

**Correct**:
```java
// Wrong (does not compile):
EditNode node = ...;
ParseState state = node.getParseState();  // Compile error

// Correct:
if (node instanceof EditNodeAbstract absNode) {
    ParseState state = absNode.getParseState();
}
```

`getEditStatus()` and `getEditMessage()`, on the other hand, are declared on `EditNode` and
work on every node type.

### 9.3 `getName()` returns lowercase

`ParseState.getName()` returns `"none"`, `"edited"`, `"pending"`, `"done"` (lowercase).
`ParseState.toString()` and `getLiteral()` return `"NONE"`, `"EDITED"`, `"PENDING"`, `"DONE"`.
Analogously for `EditStatus`: `getName()` = `"stateless"`, `"okay"`, `"warning"`, `"error"`;
`toString()` = `"STATELESS"`, `"OKAY"`, `"WARNING"`, `"ERROR"`.

For tooltips that expect uppercase, use `toString()` or capitalize.

### 9.4 No push event on parse completion

**Document** (section 2.2): "The parser updates automatically: ParseState per node,
EditStatus and EditMessage".

**Actually**: the parser mutates these values directly in the background thread. There is
**no callback** on parse completion. The `TypeParserListener` interface fires on
user changes (rename, value, child added/removed) to **trigger** a re-parse —
not when parsing is **finished**. Moreover, `EditTree` exposes only **one** `parserListener` slot
(`setParserListener`), which the `TypeParserService` itself occupies.

**Consequence**: the UI must **poll** (Swing `Timer`, approx. 200ms) to notice
state changes. This matches scenarios 4.2 and 4.5, but there it is described
as an optional delay, not as a mandatory mechanism.

### 9.5 Verified API Signatures

All of the following methods were verified against the source and exist with
matching signatures:

| Class | Method | Source |
|-------|--------|--------|
| `EditTree` | `setJsonModelDescriptor(JsonModelDescriptor)` | `EditTree.java:771` |
| `EditTree` | `startParserService()` | `EditTree.java:791` |
| `EditTree` | `stopParserService()` | `EditTree.java:803` |
| `EditTree` | `triggerFullReparse()` | `EditTree.java:1050` |
| `EditTree` | `close()` | `EditTree.java:1062` |
| `EditTree` | `isParserRunning()` | `EditTree.java:1079` |
| `EditTree` | `getParserService()` → `TypeParserService` | `EditTree.java:834` |
| `EditTree` | `getRoot()` → `EditNodeAbstract` | `EditTree.java:96` |
| `EditTree` | `getJsonModelDescriptor()` → `JsonModelDescriptor` | `EditTree.java:761` |
| `TypeParserService` | `requestParse(EditNodeAbstract)` | `TypeParserService.java:494` |
| `TypeParserService` | `requestFullParse()` | `TypeParserService.java:502` |
| `TypeParserService` | `getQueuedTaskCount()` → `int` | `TypeParserService.java:538` |
| `TypeParserService` | `getActiveThreadCount()` → `int` | `TypeParserService.java:519` |
| `TypeParserService` | `isRunning()` → `boolean` | `TypeParserService.java:174` |
| `EditNodeAbstract` | `getParseState()` → `ParseState` | `EditNodeAbstract.java:150` |
| `EditNodeAbstract` | `getLastParsedHash()` → `long` | `EditNodeAbstract.java:169` |
| `EditNode` | `getEditStatus()` → `EditStatus` | `EditNode.java:162` |
| `EditNode` | `getEditMessage()` → `String` | `EditNode.java:169` |
| `EditNodeObject` | `getJsonType()` → `JsonTypeDescriptor` | `EditNodeObject.java:182` |
| `EditNodeProperty` | `getJsonField()` → `JsonFieldDescriptor` | `EditNodeProperty.java:176` |
| `JsonTypeDescriptor` | `getTypeName()` → `String` | `JsonTypeDescriptor.java:72` |
| `JsonTypeDescriptor` | `getFields()` → `List<JsonFieldDescriptor>` | `JsonTypeDescriptor.java:169` |
| `JsonFieldDescriptor` | `getFieldName()` → `String` | `JsonFieldDescriptor.java:83` |
| `JsonFieldDescriptor` | `getTypeName()` → `String` | `JsonFieldTypeNote.java:38` (inherited) |
| `JsonFieldDescriptor` | `isRequired()` → `boolean` | `JsonFieldDescriptor.java:94` |
| `JsonModelDescriptor` | `getType(String)` → `JsonTypeDescriptor` | `JsonModelDescriptor.java:145` |

---

## 10. Integration Plan for WoodJsonJack

This plan describes how the On-the-Fly Type Parser is integrated into the WoodJsonJack Swing UI
(`D:\\git_WoodJsonJack`). The core library is in
`D:\\git_jsonCasted_edit` (editor core) and `D:\\git_jsonCasted` (model/parser).

### 10.0 Architecture Overview

```
D:\\git_jsonCasted          model and parser classes (JsonModel, JsonModelDescriptor, JsonParser)
        │
D:\\git_jsonCasted_edit      editor core (EditTree, EditNode, TypeParserService, ParseState, EditStatus)
        │
D:\\git_WoodJsonJack         Swing UI (JackEditTree, JsonJackTreeCellRenderer, JackTreeModel, ...)
```

```
Load       JackMainActions.loadJsonFile
             EditTree tree = JsonTreeConverter.fromJsonFile(file)     ← no descriptor set
             WoodResolution resolution = JsonParser.parse(file, definition, rootClass)
             descriptionTrees loaded (only as EditTree, without descriptor assignment)
             GAP A: tree.setJsonModelDescriptor(...) missing  → parser never starts

Render     JsonJackTreeCellRenderer.getTreeCellRendererComponent
             reads only getTypeKey(); no ParseState, no direct EditStatus
             GAP B: no icons, no tooltips, no EditStatus color

Refresh    JackEditTree.UndoRedoListenerImpl
             PRESENT: handleRebuildNode / handleUpdatedNode (per editId+Range)
             GAP C: no timer that picks up ParseState/EditStatus changes

Lifecycle  WoodWindow / JackEditTree
             GAP D: no stopParserService()/close() on tab switch/close
```

### Phase 0 — Obtaining the Descriptor (solved, before Phase 1)

**Goal**: Obtain one `JsonModelDescriptor` instance per loaded document.

**Finding from analysis**: `JsonTreeConverter.fromJsonFile(file)` creates an `EditTree`
**without** a `JsonModelDescriptor`. The descriptor is currently `null`. WoodJsonJack also never
calls `editTree.setJsonModelDescriptor(...)`. So the parser never starts so far.

**Solution**: description files are serialized `JsonModelDescriptor`s. The class
`JsonDescriptorDefinition` (in `de.jare.jsoncasted.model.descriptor.def`) is a
`JsonItemDefinition` that describes exactly this format — it is the meta-model that
defines how a `JsonModelDescriptor` is serialized in JSON
(`JsonTypeDescriptor`, `JsonFieldDescriptor`, `JsonModelDescriptor` as reflect classes).

The path: parse the description file with `JsonParser.parse(file, JsonDescriptorDefinition.getInstance(), ...)`,
then `JsonBuilder.buildInstance(model, true, answer)` yields the
`JsonModelDescriptor` object. This pattern is already established in WoodJsonJack:
`SettingsService.java` (L73, L101, L128) uses exactly
`JsonBuilder.buildInstance(definition.getModel(), true, item)` for settings/themes/projects.

**Concrete implementation** in `loadDescriptionFiles` (JackMainActions L155–186):

```java
import de.jare.jsoncasted.model.descriptor.JsonModelDescriptor;
import de.jare.jsoncasted.model.descriptor.def.JsonDescriptorDefinition;
import de.jare.jsoncasted.item.builder.JsonBuilder;

// In loadDescriptionFiles, loop over descriptionFileMap:
for (Map.Entry<String, String> entry : descriptionFileMap.entrySet()) {
    String modelName = entry.getKey();
    String filePath = entry.getValue();
    File descriptionFile = findDescriptionFile(filePath, originalFile);
    if (descriptionFile != null && descriptionFile.exists()) {
        // 1. Load as EditTree (existing, for tree view)
        EditTree descriptionTree = JsonTreeConverter.fromJsonFile(descriptionFile);
        descriptionTrees.put(modelName, descriptionTree);

        // 2. NEW: Parse as JsonModelDescriptor (for on-the-fly parser)
        JsonDescriptorDefinition descDef = JsonDescriptorDefinition.getInstance();
        WoodResolution descResolution = JsonParser.parse(
                descriptionFile, descDef, descDef.getRootClass());
        if (descResolution != null && descResolution.getAnswer() != null) {
            JsonModelDescriptor descriptor = (JsonModelDescriptor) JsonBuilder.buildInstance(
                    descDef.getModel(), true, descResolution.getAnswer());
            // Cache descriptor for this model (see Phase 1)
            descriptors.put(modelName, descriptor);
        }
    }
}
```

**Extend return value**: `loadDescriptionFiles` currently returns `Map<String, EditTree>`.
Either additionally return `Map<String, JsonModelDescriptor>`, or restructure the method
to a structure holding both (e.g. a `DescriptionBundle` record with
`EditTree` and `JsonModelDescriptor` per model).

**Which descriptor for the main tree?**: the descriptor whose `modelName` matches the
main document. If several models are referenced, add all as repo descriptors
to the main descriptor (`descriptor.addRepoDescriptor(synonym, repoDesc)`)
or pick the matching one. The mapping runs via `descriptionFileMap`
(model name → file path).

**Status**: Solved. No blocker anymore. `JsonDescriptorDefinition` is exactly the
`JsonItemDefinition` for description files.

**Intervention point**: `JackMainActions.loadDescriptionFiles` (L155–186).

### Phase 1 — Set descriptor, start parser (GAP A)

**Goal**: Set the `JsonModelDescriptor` on the `EditTree` so that the `TypeParserService`
starts and resolves types.

**Intervention points**:
- `JackMainActions.loadJsonFile` (L48–76): after `JsonTreeConverter.fromJsonFile(file)`
  and after descriptor acquisition from Phase 0.
- `WoodWindow.addEditorTab` (L232–244): if the descriptor is only available after tab setup.

**Change**:
```java
// In JackMainActions.loadJsonFile, after step 3 (loadDescriptionFiles):
// descriptors is the map from Phase 0 (model name → JsonModelDescriptor)
JsonModelDescriptor descriptor = descriptors.get(modelName);  // matching model
if (descriptor != null) {
    tree.setJsonModelDescriptor(descriptor);
}
```

**Behavior on set** (`EditTree.java:771–784`):
1. Stores `jsonModelDescriptor`.
2. Calls `assignTypesFromModel()` — assigns initial types to all nodes.
3. Calls `startParserService()` — starts the background parser.
4. Marks all nodes `ParseState.EDITED` and adds the root to the parse queue.
5. The parser works through the queue, sets per node `ParseState.PENDING` → `DONE` and
   `EditStatus`/`EditMessage`.

**Cache descriptor**: in the `JackTreeModel` (already present as passthrough via `getJsonModelDescriptor()`)
and possibly in `WoodWindow` for later re-parse actions.
`JsonJackAttrTableModel` (L31, L193) already pulls the descriptor via
`editor.getModel().getJsonModelDescriptor()` — once it is set on the `EditTree`,
this existing chain works automatically.

**Multiple description models**: if several description files exist, build one descriptor per model
and set the one matching the main document. The mapping runs via `descriptionFileMap`
(model name → file path, JackMainActions L162–177).

**Dependency**: Phase 0 must be solved first.

### Phase 2 — Renderer: make ParseState & EditStatus visible (GAP B)

**Goal**: the tree shows parse progress and validation status via color and tooltip.

**Intervention point**: `JsonJackTreeCellRenderer.getTreeCellRendererComponent` (L38–84).

**Current state**: two-label panel (`editLabel` = name, `infoLabel` = value). Color via
`WoodSettings.INSTANCE.getShownTheme().getColor("light." + data.getTypeKey())`. No icons,
no tooltips. `EditStatus` is not read directly — only `getTypeKey()` (object/property/array).

**Existing infrastructure**: `AScheme` (settings/theme/AScheme.java L17–27) already defines
color keys per `EditStatus`:
```
light.fore.OKAY    light.fore.WARNING    light.fore.ERROR
dark.fore.OKAY     dark.fore.WARNING     dark.fore.ERROR
```
These can be used directly.

#### Phase 2a — EditStatus color and tooltip (without icons)

**Change in `getTreeCellRendererComponent`**:

```java
if (data != null) {
    editLabel.setText(data.getName());
    String foreKey = "light." + data.getTypeKey();
    editLabel.setForeground(WoodSettings.INSTANCE.getShownTheme().getColor(foreKey));
    infoLabel.setText(data.rightString() + " ");

    // NEW: EditStatus color (overlays typeKey color on WARNING/ERROR)
    EditStatus status = data.getEditStatus();
    if (status == EditStatus.ERROR || status == EditStatus.WARNING) {
        String statusKey = "light.fore." + status.getLiteral();
        editLabel.setForeground(WoodSettings.INSTANCE.getShownTheme().getColor(statusKey));
    }

    // NEW: tooltip
    panel.setToolTipText(buildTooltip(data));
}
```

```java
private String buildTooltip(EditNode data) {
    StringBuilder sb = new StringBuilder("<html>");
    sb.append("<b>").append(escapeHtml(data.getName())).append("</b><br>");
    if (data instanceof EditNodeAbstract absNode) {
        sb.append("Parse: ").append(absNode.getParseState().getName()).append("<br>");
    }
    sb.append("Status: ").append(data.getEditStatus().getName());
    String msg = data.getEditMessage();
    if (msg != null && !msg.isEmpty()) {
        sb.append(" - ").append(escapeHtml(msg));
    }
    // Optional: type info
    if (data instanceof EditNodeObject objNode && objNode.getJsonType() != null) {
        sb.append("<br>Type: ").append(escapeHtml(objNode.getJsonType().getTypeName()));
    } else if (data instanceof EditNodeProperty propNode && propNode.getJsonField() != null) {
        sb.append("<br>Field: ").append(escapeHtml(propNode.getJsonField().getFieldName()));
    }
    sb.append("</html>");
    return sb.toString();
}
```

**Add imports**: `EditStatus`, `EditNodeAbstract`, `EditNodeObject`,
`EditNodeProperty`, `ParseState` (all from `de.jare.jsoncasted.editor.core`).

**No logic change** to `getTypeKey()` — purely additive. Existing coloring
remains as fallback (on `STATELESS`/`OKAY`).

#### Phase 2b — ParseState icon (optional, later)

`EDITED`/`PENDING` → small indicator (e.g. yellow dot / spinner symbol);
`DONE`/`NONE` → neutral. The renderer currently has no icons — icon resources must be
obtained and attached to the panel. Recommendation: do 2a first (colors+tooltips), then 2b.

**Dependency**: Phase 1 (otherwise `EditStatus` is always `STATELESS` and `ParseState`
always `NONE`). Phase 3 (otherwise the display stays static — only the initial state is
painted, updates are not visible).

### Phase 3 — Reactive refresh via timer (GAP C)

**Goal**: state changes of the background parser become visible in the UI without
the user having to refresh manually.

**Rationale**: since there is no push event on parse completion (see section 9.4),
the UI must poll.

**Intervention point**: `JackEditTree` — new `javax.swing.Timer` per visible
`JackEditTree`.

**Mechanism**:

1. **Timer**: `javax.swing.Timer` with approx. 200ms interval, runs on the EDT.
2. **What to poll**: walk all visible `EditNodeAbstract` via `JackTreeModel`
   and check whether `getParseState()` or `getEditStatus()` or `getEditMessage()`
   changed since the last tick.
3. **What to update**: use the existing helpers `handleRebuildNode`/`handleUpdatedNode`
   in `JackEditTree.UndoRedoListenerImpl` (L296–330). `handleUpdatedNode`
   (`JackEditTree.java:315–330`) calls `model.nodeChanged(swingNode)`, which re-triggers the renderer
   for that node → Phase 2 then shows the new state.

**Efficiency** (document §5.2):

- **Dirty set**: cache the last seen `(parseState, editStatus, editMessage)` per node.
  Only repaint changed nodes. Alternative: only walk nodes whose
  `getParseState() != DONE` (after edit pauses there are few). Once `DONE` is reached,
  remove from the observation set.
- **Don't** repaint all nodes on every tick — call `nodeChanged()` only for
  actually changed ones.
- **Batching**: collect several changed nodes per tick and summarize them in one
  `DefaultTreeModel` update block.

**Thread safety**: `ParseState`/`EditStatus` are written by the parser thread, only read by
the EDT — that is safe (document §5.1). Occasionally stale displays
are corrected on the next tick — cosmetic, acceptable.

**Tab visibility**: stop the timer when the document tab is not visible
(`WoodWindow.centerTabs` `ChangeListener`), to save CPU.

**Sketch**:

```java
// In JackEditTree, new field:
private Timer parseRefreshTimer;
private final Map<Long, ParseState> lastParseStates = new HashMap<>();  // editId → state

// In the constructor (after jtree setup):
parseRefreshTimer = new Timer(200, e -> refreshParseStates());
parseRefreshTimer.start();

private void refreshParseStates() {
    JackTreeModel model = getModel();
    if (model == null || model.getEditTree() == null) return;
    EditNodeAbstract root = model.getEditTree().getRoot();
    if (root == null) return;
    // Check recursively:
    checkNodeChanged(root, model);
}

private void checkNodeChanged(EditNodeAbstract node, JackTreeModel model) {
    Long id = node.getEditId();
    ParseState current = node.getParseState();
    ParseState last = lastParseStates.get(id);
    if (last != current) {
        lastParseStates.put(id, current);
        // Find Swing node and repaint:
        DefaultMutableTreeNode swingNode = model.findNodeByIdAndRange(
                node.getEditId(), node.getLeftRange(), node.getTimesRange());
        if (swingNode != null) {
            model.nodeChanged(swingNode);
        }
    }
    for (EditNode child : node.getChildren()) {
        if (child instanceof EditNodeAbstract absChild) {
            checkNodeChanged(absChild, model);
        }
    }
}
```

**Dependency**: Phase 1 (without a parser there are no state changes). Phase 2 (without a renderer
state changes remain invisible). Phases 2 and 3 can proceed in parallel/iteratively.

### Phase 4 — Lifecycle & controller fan-out (GAP D)

**Goal**: cleanly stop parser and timer when documents are closed/switched.

**Current state**: `WoodWindow` and `JackEditTree` have no `close()`/`dispose()` methods.
Tabs are managed via `centerTabs` (JTabbedPane). There is no tab closing and no
`WindowListener` for `windowClosing`.

#### Phase 4a — bind timer to lifecycle

- Start timer when the tab is created (`WoodWindow.addEditorTab`).
- Stop timer when the tab is closed or hidden.
- `WoodWindow` needs a `ChangeListener` on `centerTabs` to pause timers
  when the tab is not visible.

#### Phase 4b — stop parser on close

- In a new `closeEditorTab` method (or `dispose`): call `editTree.stopParserService()`
  and `editTree.close()` (document §3.1).
- Currently `close()` is never called — add it on tab close or `windowClosing`.

**Intervention points**:
- `WoodWindow`: tab closing routine (new), `WindowListener.windowClosing` (new).
- `JackEditTree`: `dispose()` override (new), timer field + `stopTimer()`.

#### Phase 4c — controller fan-out (optional)

Provide a parser event channel in `JackMasterControl` analogous to `UndoRedoListener`, in case
several `JackEditTree` instances (left/right, multiple tabs) should later be polled/updated
synchronously. Not required for phases 1–3, since each `JackEditTree` can hold its own
timer.

### Phase 5 — Manual re-parse action (optional)

**Goal**: let the user trigger a full re-parse manually (e.g. after model changes).

**Intervention point**: `JackMainMenu` — new menu entry "Re-parse Types".

```java
// In JackMainActions or as own action:
editTree.triggerFullReparse();
```

Low priority, since edit changes trigger a re-parse automatically anyway. Only useful
after model changes or as a debug aid.

### 10.1 Order & Dependencies

```
Phase 0 (obtain descriptor)           ← solved (JsonDescriptorDefinition)
   │
   ▼
Phase 1 (setJsonModelDescriptor)           ← parser starts
   │
   ├──► Phase 2 (renderer: status/tooltip) ← visible
   │
   └──► Phase 3 (timer refresh)            ← needed so Phase 2 becomes live
            │
            ▼
        Phase 4 (lifecycle)                ← cleanup
            │
            ▼
        Phase 5 (manual re-parse)        ← optional
```

- Phase 1 is the hard prerequisite for everything.
- Phases 2 and 3 can proceed in parallel/iteratively; without Phase 3, Phase 2 stays static
  (only the initial state is painted).
- Phase 4 should follow Phase 3 promptly, so timers/parser don't run idle.

### 10.2 File Overview: what changes where

| Phase | File (WoodJsonJack) | Kind of change |
|-------|---------------------|----------------|
| 0 | `ui/JackMainActions.java` | descriptor acquisition in `loadDescriptionFiles`: `JsonParser.parse` + `JsonBuilder.buildInstance` with `JsonDescriptorDefinition` (new logic, plus new imports) |
| 1 | `ui/JackMainActions.java` | `tree.setJsonModelDescriptor(descriptor)` in `loadJsonFile` (1 line + descriptor variable) |
| 2a | `ui/JsonJackTreeCellRenderer.java` | `EditStatus` color, `buildTooltip`, new imports (additive) |
| 2b | `ui/JsonJackTreeCellRenderer.java` | icon support (new, optional) |
| 3 | `ui/JackEditTree.java` | timer field, `refreshParseStates`, `checkNodeChanged` (new) |
| 4a | `ui/WoodWindow.java` | `ChangeListener` on `centerTabs`, timer pause (new) |
| 4b | `ui/WoodWindow.java`, `ui/JackEditTree.java` | `closeEditorTab`, `dispose`, `stopParserService` (new) |
| 5 | `ui/JackMainMenu.java` | menu entry "Re-parse Types" (new, optional) |

---

## 11. Phase Status

| Phase | Description | Status | Elaborated | Blocker |
|-------|-------------|--------|------------|---------|
| **0** | Obtain descriptor | **Solved** | **Yes** — `JsonDescriptorDefinition` + `JsonBuilder.buildInstance`, concrete code sketch, pattern from `SettingsService` confirmed | None |
| **1** | Set descriptor, start parser | Ready | **Yes** — `setJsonModelDescriptor`, intervention point and behavior documented | None (Phase 0 solved) |
| **2a** | Renderer: EditStatus color + tooltip | Ready | **Yes** — concrete code sketch, imports, AScheme keys identified | Phase 1 |
| **2b** | Renderer: ParseState icon | Optional | **No** — icon resources not defined, only approach | — |
| **3** | Timer refresh | Ready | **Yes** — concrete code sketch, dirty-set strategy, thread safety, efficiency | Phase 1, 2 |
| **4a** | Timer to lifecycle | Ready | **Yes** — intervention points identified, but no tab-closing routine exists (must be built new) | — |
| **4b** | Stop parser on close | Ready | **Yes** — methods identified (`stopParserService`, `close`), but no `close`/`dispose` hooks exist (must be built new) | — |
| **4c** | Controller fan-out | Optional | Partially — only approach, not required for Phase 1–3 | — |
| **5** | Manual re-parse action | Optional | **Yes** — one-liner `triggerFullReparse`, menu entry | — |

### Assessment per Phase

**Phase 0 — sufficiently elaborated (solved)**:
Description files are serialized `JsonModelDescriptor`s. `JsonDescriptorDefinition`
(in `de.jare.jsoncasted.model.descriptor.def`) is the `JsonItemDefinition` that describes
this format. The path: `JsonParser.parse(file, JsonDescriptorDefinition.getInstance(), rootClass)`
→ `JsonBuilder.buildInstance(model, true, answer)` yields the `JsonModelDescriptor` object.
The pattern `JsonBuilder.buildInstance(definition.getModel(), true, item)` is already established in WoodJsonJack
in `SettingsService.java` (L73, L101, L128). Concrete code sketch is in the plan. No blocker anymore.

**Phase 1 — sufficiently elaborated**:
Intervention point (`JackMainActions.loadJsonFile` after `loadDescriptionFiles`), the line
`tree.setJsonModelDescriptor(descriptor)` with the descriptor from the Phase-0 map, and the
auto-start behavior are documented. The existing chain `JsonJackAttrTableModel` →
`JackTreeModel.getJsonModelDescriptor()` → `editTree.getJsonModelDescriptor()` works
automatically once the descriptor is set.

**Phase 2a — sufficiently elaborated**:
Concrete code sketch for `buildTooltip` and `EditStatus` color. `AScheme` color keys
identified (`light.fore.<status>`). `getParseState()` cast to `EditNodeAbstract`
taken into account. `escapeHtml` helper sketched. Additive to the existing logic —
no breaking change.

**Phase 2b — not sufficiently elaborated**:
Only approach ("icon on EDITED/PENDING"). Icon resources are not defined, no
mechanism described for how icons get into the panel. Marked optional —
can be supplemented later.

**Phase 3 — sufficiently elaborated**:
Concrete code sketch with `Timer`, `lastParseStates` map, recursive `checkNodeChanged`,
reuse of `model.findNodeByIdAndRange` and `model.nodeChanged`. Efficiency
strategy (dirty set, only observe `!= DONE`) and thread safety discussed. Tab
visibility pause mentioned.

**Phase 4a — sufficiently elaborated**:
Intervention points identified (`WoodWindow.centerTabs`, `ChangeListener`). However,
no tab-closing routine exists yet — it must be built new. The plan
says this, but the code draft for it is missing.

**Phase 4b — sufficiently elaborated**:
Methods (`stopParserService`, `close`) and intervention points (`windowClosing`, `dispose`)
identified. As with 4a: the hooks do not exist yet and must be built new.
The plan states this explicitly.

**Phase 4c — partially elaborated**:
Only approach ("parser event channel analogous to `UndoRedoListener`"). Marked optional —
not required for Phases 1–3, since each `JackEditTree` holds its own timer.

**Phase 5 — sufficiently elaborated**:
One-liner `editTree.triggerFullReparse()`, menu entry. Trivial, optional.
