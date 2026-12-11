package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import java.io.File;
import org.testng.annotations.Test;

public class ScratchEditTreeNGTest {

    @Test
    public void dumpBundleOpenPaths() throws Exception {
        final File dir = new File("sandbox/project001/json/otherBundle");
        final File main = new File(dir, "test_write_5args.json");
        final File sub = new File(dir, "test_write_5args_4.json");

        System.out.println("SCRATCH A: EditBundle.open(main)");
        EditBundle b1 = EditBundle.open(main);
        try {
            EditTree t = b1.getMainTree();
            System.out.println("SCRATCH A mainTree origin=" + t.getOriginFile()
                    + " provider=" + t.getProviderName()
                    + " model=" + (t.getJsonModelDescriptor() != null ? t.getJsonModelDescriptor().getModelName() : null));
            for (String s : b1.getSortedSynonyms()) {
                EditTree st = b1.findBySynonym(s);
                System.out.println("SCRATCH A synonym=" + s + " origin=" + (st != null ? st.getOriginFile() : null)
                        + " model=" + (st != null && st.getJsonModelDescriptor() != null ? st.getJsonModelDescriptor().getModelName() : null));
            }
        System.out.println("SCRATCH D: bundle.resolveLink cross links");
        for (String link : new String[]{"test_write_5args_4::101", "test_write_5args_4::1", "this::1"}) {
            de.jare.jsoncasted.editor.core.EditNodeAbstract hit = b1.resolveLink(link);
            System.out.println("SCRATCH D resolveLink " + link + " -> " + (hit != null ? hit.getName() + "@" + hit.getEditId() : "NULL"));
        }
        EditTree subT = b1.findBySynonym("test_write_5args_4");
        System.out.println("SCRATCH D sub linkingSet keys=" + (subT != null && subT.getLinkingSet() != null ? subT.getLinkingSet().getUnmodifiableObjectIdMap().keySet() : "none"));
        System.out.println("SCRATCH D main linkingSet keys=" + (b1.getMainTree().getLinkingSet() != null ? b1.getMainTree().getLinkingSet().getUnmodifiableObjectIdMap().keySet() : "none"));
        } finally { b1.close(); }

        System.out.println("SCRATCH B: EditBundle.open(sub)");
        EditBundle b2 = EditBundle.open(sub);
        try {
            EditTree t = b2.getMainTree();
            System.out.println("SCRATCH B rootCast=" + (t.getRoot() instanceof de.jare.jsoncasted.editor.core.EditNodeObject o ? o.getCastName() : null) + " rootType=" + (t.getRootType() != null ? t.getRootType().getTypeName() : null));
            System.out.println("SCRATCH B mainTree origin=" + t.getOriginFile()
                    + " provider=" + t.getProviderName()
                    + " model=" + (t.getJsonModelDescriptor() != null ? t.getJsonModelDescriptor().getModelName() : null));
            for (String s : b2.getSortedSynonyms()) {
                EditTree st = b2.findBySynonym(s);
                System.out.println("SCRATCH B synonym=" + s + " origin=" + (st != null ? st.getOriginFile() : null)
                        + " model=" + (st != null && st.getJsonModelDescriptor() != null ? st.getJsonModelDescriptor().getModelName() : null));
            }
        } finally { b2.close(); }

        System.out.println("SCRATCH E: DependenciesPaneController.resolve on main stub");
        {
            EditBundle b = EditBundle.open(main);
            try {
                de.jare.tree.control.JackMasterControl master = new de.jare.tree.control.JackMasterControl();
                JackEditTreeContainer c = new JackEditTreeContainer(master, "this", "this");
                c.getLeftTree().getTree().setModel(new de.jare.tree.control.model.JackTreeModel(b.getMainTree()));
                DependenciesPaneController ctrl = c.getDependenciesController();
                ctrl.setBundle(b);
                System.out.println("SCRATCH E bundle set=" + (ctrl != null));
                EditNodeAbstract stub = findLinkStub(b.getMainTree().getRoot(), "test_write_5args_4::101");
                System.out.println("SCRATCH E stub=" + (stub != null ? stub.getName() + " link=" + stub.getLinkTarget() : "NULL"));
                if (stub != null) {
                    DependenciesPaneController.LinkResolution r = ctrl.resolve(stub);
                    System.out.println("SCRATCH E resolve dangling=" + r.dangling() + " link=" + r.link()
                            + " target=" + (r.target() != null ? r.target().getName() : "null")
                            + " tree=" + (r.tree() != null ? r.tree().getOriginFile() : "null"));
                }
            } finally { b.close(); }
        }
        System.out.println("SCRATCH F: resolve WITHOUT session bundle (enclosing bundle fallback)");
        {
            de.jare.tree.control.JackMasterControl master = new de.jare.tree.control.JackMasterControl();
            JackEditTreeContainer c = new JackEditTreeContainer(master, "this", "this");
            EditTree mainTree = JsonTreeConverter.fromJsonFile(main);
            c.getLeftTree().getTree().setModel(new de.jare.tree.control.model.JackTreeModel(mainTree));
            DependenciesPaneController ctrl = c.getDependenciesController();
            // no setBundle!
            EditNodeAbstract stub = findLinkStub(mainTree.getRoot(), "test_write_5args_4::101");
            DependenciesPaneController.LinkResolution r = ctrl.resolve(stub);
            System.out.println("SCRATCH F resolve dangling=" + r.dangling() + " link=" + r.link()
                    + " target=" + (r.target() != null ? r.target().getName() : "null")
                    + " tree=" + (r.tree() != null ? r.tree().getOriginFile() : "null"));
        }
        System.out.println("SCRATCH G: parser assignment main(direct) vs sub(fallback)");
        for (File f : new File[]{main, sub}) {
            EditTree t = JsonTreeConverter.fromJsonFile(f);
            Thread.sleep(1200); // let the soft parser service run
            System.out.println("SCRATCH G file=" + f.getName() + " model=" + (t.getJsonModelDescriptor()!=null?t.getJsonModelDescriptor().getModelName():null) + " rootCast=" + (t.getRoot() instanceof de.jare.jsoncasted.editor.core.EditNodeObject o ? o.getCastName() : null));
            dumpTypes(t.getRoot(), 0);
        }
        System.out.println("SCRATCH H: declarationOf with real Seed model");
        {
            EditTree left = JsonTreeConverter.fromJsonFile(main);
            Thread.sleep(1200);
            de.jare.tree.control.JackMasterControl master = new de.jare.tree.control.JackMasterControl();
            JackEditTreeContainer c = new JackEditTreeContainer(master, "this", "this");
            c.getLeftTree().getTree().setModel(new de.jare.tree.control.model.JackTreeModel(left));
            ModelViewController ctrl = c.getModelController();
            ctrl.activate();
            Thread.sleep(300);
            System.out.println("SCRATCH H modelTree=" + (ctrl.getModelTree() != null));
            if (ctrl.getModelTree() != null) {
                dumpTypes(ctrl.getModelTree().getRoot(), 0);
            }
            EditNodeAbstract mainLogging = findByName(left.getRoot(), "mainLogging");
            EditNodeAbstract level = findByName(left.getRoot(), "level");
            System.out.println("SCRATCH H mainLogging prop jsonField=" + (mainLogging instanceof de.jare.jsoncasted.editor.core.EditNodeProperty p ? p.getJsonField() : "n/a"));
            System.out.println("SCRATCH H level prop jsonField=" + (level instanceof de.jare.jsoncasted.editor.core.EditNodeProperty p ? (p.getJsonField()!=null?p.getJsonField().getFieldName():null) : "n/a")
                + " parent=" + (level != null ? level.getParent().getClass().getSimpleName() : null)
                + " parentType=" + (level != null && level.getParent() instanceof de.jare.jsoncasted.editor.core.EditNodeObject o ? o.getJsonType() : null));
            System.out.println("SCRATCH H fieldName(mainLogging)=" + (((de.jare.jsoncasted.editor.core.EditNodeProperty) mainLogging).getJsonField() != null ? ((de.jare.jsoncasted.editor.core.EditNodeProperty) mainLogging).getJsonField().getFieldName() : "null"));
            System.out.println("SCRATCH H typeName(root)=" + (((de.jare.jsoncasted.editor.core.EditNodeObject) left.getRoot()).getJsonType() != null ? ((de.jare.jsoncasted.editor.core.EditNodeObject) left.getRoot()).getJsonType().getTypeName() : "null"));
            dumpDeep(ctrl.getModelTree().getRoot(), 0, "fields");
            System.out.println("SCRATCH H decl(mainLogging obj)=" + (ctrl.declarationOf(mainLogging) != null ? ctrl.declarationOf(mainLogging).getName() : "NULL"));
            System.out.println("SCRATCH H decl(level prop)=" + (ctrl.declarationOf(level) != null ? ctrl.declarationOf(level).getName() : "NULL"));
        }
        System.out.println("SCRATCH I: fieldarray fixture repro");
        {
            java.nio.file.Path dirI = java.nio.file.Files.createTempDirectory("scratch-i");
            java.nio.file.Files.writeString(dirI.resolve("model.json"),
                "{\"modelName\": \"M\", \"rootNodeCast\": \"Person\", \"describedTypes\": {\"Person\": {\"typeName\": \"Person\", "
                + "\"nodeType\": \"OBJECT\", \"primitive\": false, \"reflective\": false, "
                + "\"fields\": [{\"fieldName\": \"name\", \"typeName\": \"String\", \"collectionType\": \"none\", "
                + "\"required\": false, \"constructorParam\": false, \"getter\": \"getName\", \"setter\": \"setName\"}]}}}");
            java.nio.file.Files.writeString(dirI.resolve("config.json"),
                "{\"_woodModel\": {\"fileName\": \"" + dirI.resolve("model.json").toAbsolutePath().toString().replace("\\", "\\\\") + "\"}, \"person\": {\"name\": \"Alice\"}}");
            EditTree left = JsonTreeConverter.fromJsonFile(dirI.resolve("config.json").toFile());
            Thread.sleep(1000);
            de.jare.tree.control.JackMasterControl master = new de.jare.tree.control.JackMasterControl();
            JackEditTreeContainer c = new JackEditTreeContainer(master, "this", "this");
            c.getLeftTree().getTree().setModel(new de.jare.tree.control.model.JackTreeModel(left));
            ModelViewController ctrl = c.getModelController();
            ctrl.activate();
            Thread.sleep(300);
            System.out.println("SCRATCH I modelTree=" + (ctrl.getModelTree() != null) + " model=" + (left.getJsonModelDescriptor()!=null?left.getJsonModelDescriptor().getModelName():null) + " rootCast=" + (((de.jare.jsoncasted.editor.core.EditNodeObject)left.getRoot()).getCastName()));
            dumpTypes(left.getRoot(), 0);
            if (ctrl.getModelTree() != null) dumpDeep(ctrl.getModelTree().getRoot(), 0, "x");
            EditNodeAbstract nameProp = findByName(left.getRoot(), "name");
            System.out.println("SCRATCH I nameProp=" + nameProp + " jsonField=" + (nameProp instanceof de.jare.jsoncasted.editor.core.EditNodeProperty pr ? pr.getJsonField() : "n/a"));
            System.out.println("SCRATCH I decl(nameProp)=" + (ctrl.declarationOf(nameProp) != null ? ctrl.declarationOf(nameProp).getName() : "NULL"));
            EditNodeAbstract keyProp = findByName(ctrl.getModelTree().getRoot(), "Person");
            System.out.println("SCRATCH I keyProp=" + (keyProp != null ? keyProp.getClass().getSimpleName() + " childCount=" + keyProp.getChildCount() : "NULL"));
            if (keyProp != null && keyProp.getChildCount() > 0) {
                EditNodeAbstract val = keyProp.getChildAt(0);
                System.out.println("SCRATCH I value=" + val.getClass().getSimpleName() + " jsonType=" + (val instanceof de.jare.jsoncasted.editor.core.EditNodeObject vo ? vo.getJsonType() : "n/a"));
            }
            java.lang.reflect.Field f = ModelViewController.class.getDeclaredField("typeNodeIndex");
            f.setAccessible(true);
            java.util.IdentityHashMap<?,?> idx = (java.util.IdentityHashMap<?,?>) f.get(ctrl);
            System.out.println("SCRATCH I typeNodeIndex size=" + (idx != null ? idx.size() : -1) + " keys=" + (idx != null ? idx.values() : null));
        }
        System.out.println("SCRATCH J: map-style fixture (no typeName in entry)");
        {
            java.nio.file.Path dirJ = java.nio.file.Files.createTempDirectory("scratch-j");
            java.nio.file.Files.writeString(dirJ.resolve("meta3.json"),
                "{\"describedTypes\": {\"Person\": {\"fields\": {\"name\": {\"type\": \"String\"}}}}}");
            java.nio.file.Files.writeString(dirJ.resolve("config.json"),
                "{\"a\": {\"name\": \"Alice\"}, \"b\": {\"name\": \"Bob\"}}");
            EditTree left = JsonTreeConverter.fromJsonFile(dirJ.resolve("config.json").toFile());
            // set descriptor manually like the test does via setDescriptionFilePath + openModel
            de.jare.tree.control.JackMasterControl master = new de.jare.tree.control.JackMasterControl();
            JackEditTreeContainer c = new JackEditTreeContainer(master, "this", "this");
            c.getLeftTree().getTree().setModel(new de.jare.tree.control.model.JackTreeModel(left));
            ModelViewController ctrl = c.getModelController();
            java.lang.reflect.Method m = EditTree.class.getDeclaredMethod("setDescriptionFilePath", String.class);
            m.setAccessible(true);
            m.invoke(left, dirJ.resolve("meta3.json").toString());
            ctrl.activate();
            Thread.sleep(300);
            java.lang.reflect.Field f = ModelViewController.class.getDeclaredField("typeNodeIndex");
            f.setAccessible(true);
            java.util.IdentityHashMap<?,?> idx = (java.util.IdentityHashMap<?,?>) f.get(ctrl);
            System.out.println("SCRATCH J typeNodeIndex=" + (idx != null ? idx.values() : null) + " modelTree=" + (ctrl.getModelTree() != null));
            EditNodeAbstract keyProp = findByName(ctrl.getModelTree().getRoot(), "Person");
            System.out.println("SCRATCH J keyProp=" + (keyProp != null ? keyProp.getClass().getSimpleName() : "NULL"));
            java.lang.reflect.Field ff = ModelViewController.class.getDeclaredField("fieldNodeIndex");
            ff.setAccessible(true);
            System.out.println("SCRATCH J fieldNodeIndex=" + ((java.util.IdentityHashMap<?,?>) ff.get(ctrl)).values());
            dumpDeep(ctrl.getModelTree().getRoot(), 0, "x");
            // left: two Person objects with name props
            EditNodeAbstract a = asObject(findByName(left.getRoot(), "a"));
            EditNodeAbstract b = asObject(findByName(left.getRoot(), "b"));
            ((de.jare.jsoncasted.editor.core.EditNodeObject) a).setJsonType(new de.jare.jsoncasted.model.descriptor.JsonTypeDescriptor("Person"));
            ((de.jare.jsoncasted.editor.core.EditNodeObject) b).setJsonType(new de.jare.jsoncasted.model.descriptor.JsonTypeDescriptor("Person"));
            ((de.jare.jsoncasted.editor.core.EditNodeProperty) findByName(a, "name")).setJsonField(new de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor("name", "String"));
            ((de.jare.jsoncasted.editor.core.EditNodeProperty) findByName(b, "name")).setJsonField(new de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor("name", "String"));
            System.out.println("SCRATCH J instancesOfType=" + ctrl.instancesOfType("Person").size() + " instancesOfField=" + ctrl.instancesOfField("Person#name").size());
            EditNodeAbstract nameKey = findByName(ctrl.getModelTree().getRoot(), "name");
            System.out.println("SCRATCH J nameKey=" + (nameKey != null ? nameKey.getClass().getSimpleName() + " children=" + nameKey.getChildCount() : "NULL"));
            // simulate select + syncRightNow
            java.lang.reflect.Field pf = ModelViewController.class.getDeclaredField("pendingRightNode");
            pf.setAccessible(true);
            pf.set(ctrl, nameKey);
            ctrl.syncRightNow();
            java.lang.reflect.Method gl = ModelViewController.class.getDeclaredMethod("getCurrentLefts");
            java.util.List<?> lefts = (java.util.List<?>) gl.invoke(ctrl);
            System.out.println("SCRATCH J after syncRightNow lefts=" + (lefts != null ? lefts.stream().map(x -> ((EditNodeAbstract)x).getName()).toList() : null));
        }
        System.out.println("SCRATCH K: array/map typed nodes + both directions");
        {
            EditTree left = JsonTreeConverter.fromJsonFile(main);
            Thread.sleep(1200);
            de.jare.tree.control.JackMasterControl master = new de.jare.tree.control.JackMasterControl();
            JackEditTreeContainer c = new JackEditTreeContainer(master, "this", "this");
            c.getLeftTree().getTree().setModel(new de.jare.tree.control.model.JackTreeModel(left));
            ModelViewController ctrl = c.getModelController();
            ctrl.activate();
            Thread.sleep(300);
            // find left nodes with generic/array/map-ish types
            java.util.List<EditNodeAbstract> interesting = new java.util.ArrayList<>();
            collectInteresting(left.getRoot(), interesting);
            for (EditNodeAbstract nd : interesting) {
                String tn = nd instanceof de.jare.jsoncasted.editor.core.EditNodeObject o && o.getJsonType() != null ? o.getJsonType().getTypeName()
                        : (nd instanceof de.jare.jsoncasted.editor.core.EditNodeProperty pr && pr.getJsonField() != null ? pr.getJsonField().getTypeName() : null);
                EditNodeAbstract decl = ctrl.declarationOf(nd);
                System.out.println("SCRATCH K left=" + nd.getClass().getSimpleName() + " name=" + nd.getName() + " type=" + tn
                        + " -> decl=" + (decl != null ? decl.getClass().getSimpleName() + ":" + decl.getName() : "NULL"));
                if (decl != null) {
                    java.lang.reflect.Field pf = ModelViewController.class.getDeclaredField("pendingRightNode");
                    pf.setAccessible(true);
                    pf.set(ctrl, decl);
                    ctrl.syncRightNow();
                    java.lang.reflect.Method gl = ModelViewController.class.getDeclaredMethod("getCurrentLefts");
                    java.util.List<?> lefts = (java.util.List<?>) gl.invoke(ctrl);
                    System.out.println("SCRATCH K   back: lefts=" + (lefts != null && !lefts.isEmpty() ? lefts.stream().map(x -> ((EditNodeAbstract)x).getClass().getSimpleName()+":"+((EditNodeAbstract)x).getName()).toList() : "EMPTY"));
                }
            }
        }
        System.out.println("SCRATCH C: JsonTreeConverter.fromJsonFile(sub)");
        EditTree t3 = JsonTreeConverter.fromJsonFile(sub);
        System.out.println("SCRATCH C rootCast=" + (t3.getRoot() instanceof de.jare.jsoncasted.editor.core.EditNodeObject o ? o.getCastName() : null) + " rootType=" + (t3.getRootType() != null ? t3.getRootType().getTypeName() : null));
        System.out.println("SCRATCH C origin=" + t3.getOriginFile()
                + " model=" + (t3.getJsonModelDescriptor() != null ? t3.getJsonModelDescriptor().getModelName() : null));
    }

    private static EditNodeAbstract findLinkStub(EditNodeAbstract node, String link) {
        if (node == null) return null;
        if (link.equals(node.getLinkTarget())) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            EditNodeAbstract hit = findLinkStub(node.getChildAt(i), link);
            if (hit != null) return hit;
        }
        return null;
    }

    private static void dumpTypes(EditNodeAbstract node, int depth) {
        if (node == null || depth > 4) return;
        String extra = "";
        if (node instanceof de.jare.jsoncasted.editor.core.EditNodeObject o) {
            extra = " jsonType=" + (o.getJsonType() != null ? o.getJsonType().getTypeName() : null);
        } else if (node instanceof de.jare.jsoncasted.editor.core.EditNodeProperty pr) {
            extra = " jsonField=" + (pr.getJsonField() != null ? pr.getJsonField().getFieldName() : null);
        }
        System.out.println("SCRATCH G   " + "  ".repeat(depth) + node.getClass().getSimpleName() + " name=" + node.getName() + extra);
        for (int i = 0; i < node.getChildCount(); i++) dumpTypes(node.getChildAt(i), depth + 1);
    }

    private static EditNodeAbstract findByName(EditNodeAbstract node, String name) {
        if (node == null) return null;
        if (name.equals(node.getName())) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            EditNodeAbstract hit = findByName(node.getChildAt(i), name);
            if (hit != null) return hit;
        }
        return null;
    }

    private static void dumpDeep(EditNodeAbstract node, int depth, String onlyUnder) {
        if (node == null || depth > 8) return;
        System.out.println("SCRATCH H deep " + "  ".repeat(depth) + node.getClass().getSimpleName() + " name=" + node.getName());
        for (int i = 0; i < node.getChildCount(); i++) dumpDeep(node.getChildAt(i), depth + 1, onlyUnder);
    }

    private static void collectInteresting(EditNodeAbstract node, java.util.List<EditNodeAbstract> out) {
        if (node == null) return;
        String tn = null;
        if (node instanceof de.jare.jsoncasted.editor.core.EditNodeObject o && o.getJsonType() != null) tn = o.getJsonType().getTypeName();
        if (node instanceof de.jare.jsoncasted.editor.core.EditNodeProperty pr && pr.getJsonField() != null) tn = pr.getJsonField().getTypeName();
        if (tn != null && (tn.contains("JsonInstance") || tn.contains("[]") || tn.contains("List") || tn.contains("Map"))) out.add(node);
        for (int i = 0; i < node.getChildCount(); i++) collectInteresting(node.getChildAt(i), out);
    }

    private static EditNodeAbstract asObject(EditNodeAbstract node) {
        if (node instanceof de.jare.jsoncasted.editor.core.EditNodeProperty p && p.getChildCount() > 0) return p.getChildAt(0);
        return node;
    }
}
