import de.jare.harness.*;
import de.jare.tree.ui.harness.HarnessViewPanel;
import javax.swing.JTree;
import javax.swing.tree.*;
import java.nio.file.*;

public class ViewTreeProbe {
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("viewprobe");
        HarnessService service = new HarnessService(tmp.toFile(), null);
        HarnessInstance inst = service.runTask("AskAi", args[0]);
        HarnessViewPanel panel = new HarnessViewPanel();
        panel.bind(inst, new HarnessEngine(HarnessService.defaultModel(), inst, null));
        javax.swing.SwingUtilities.invokeAndWait(() -> {});
        JTree tree = findTree(panel);
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) tree.getModel().getRoot();
        dump(root, 0);
    }
    static JTree findTree(java.awt.Container c) {
        for (var comp : c.getComponents()) {
            if (comp instanceof JTree t) return t;
            if (comp instanceof java.awt.Container cc) { JTree t = findTree(cc); if (t != null) return t; }
        }
        return null;
    }
    static void dump(DefaultMutableTreeNode n, int d) {
        Object u = n.getUserObject();
        String label = u instanceof TaskData t ? "#" + t.getId() + " " + t.getTitle() : String.valueOf(u);
        System.out.println("  ".repeat(d) + label);
        for (int i = 0; i < n.getChildCount(); i++) dump((DefaultMutableTreeNode) n.getChildAt(i), d + 1);
    }
}
