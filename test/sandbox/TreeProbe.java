import de.jare.harness.HarnessService;
import de.jare.harness.TaskData;
import java.nio.file.*;

public class TreeProbe {
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("treeprobe");
        HarnessService service = new HarnessService(tmp.toFile(), null);
        var inst = service.runTask("AskAi", args[0]);
        print(inst.getRoot(), 0);
    }
    static void print(TaskData t, int depth) {
        System.out.println("  ".repeat(depth) + "#" + t.getId() + " [" + t.getStatus() + "] " + t.getTitle());
        for (TaskData c : t.getChildren()) print(c, depth + 1);
    }
}
