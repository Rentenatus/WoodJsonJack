package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;

public class ScratchStubNGTest {

    @Test
    public void dumpStubsSingleFileLane() throws Exception {
        final File main = new File("sandbox/project001/json/otherBundle/test_write_5args.json");
        final EditTree tree = JsonTreeConverter.fromJsonFile(main);
        final List<EditNodeObject> stubs = new ArrayList<>();
        collect(tree.getRoot(), stubs);
        for (EditNodeObject s : stubs) {
            System.out.println("SCRATCH single-lane stub name=" + s.getName()
                    + " linkTarget=" + s.getLinkTarget()
                    + " objektId=" + s.getObjektId()
                    + " childCount=" + s.getChildCount());
            for (int i = 0; i < s.getChildCount(); i++) {
                System.out.println("SCRATCH   child[" + i + "]=" + s.getChildAt(i).getName());
            }
        }
        System.out.println("SCRATCH single-lane total stubs=" + stubs.size());
    }

    private static void collect(EditNodeAbstract node, List<EditNodeObject> out) {
        if (node instanceof EditNodeObject o && o.getLinkTarget() != null && !o.getLinkTarget().isEmpty()) {
            out.add(o);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collect(node.getChildAt(i), out);
        }
    }
}
