import de.jare.harness.HarnessService;
import de.jare.harness.HarnessInstance;
import java.io.File;
import java.nio.file.*;

public class SplitTraceProbe {
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("probeproj3");
        HarnessService service = new HarnessService(tmp.toFile(), null);
        service.addCommandListener(e -> {
            String act = "";
            if (e.command instanceof de.jare.harness.TaskCommands.AppendCalcCall acc) {
                de.jare.harness.LoopAction la = acc.res().getLoopAction();
                if (la != null && la.flow() != de.jare.harness.LoopAction.Flow.CONTINUE)
                    act = " ACTION=" + la.flow() + " " + la.getClass().getSimpleName();
            }
            if (e.command instanceof de.jare.harness.TaskCommands.SplitInto)
                act = " SPLITINTO";
            if (!act.isEmpty() || e.command instanceof de.jare.harness.TaskCommands.SetStatus)
                System.out.println("#" + e.seq + " " + e.loopId + "/" + e.loopItemId + "/" + e.trigger
                    + " " + e.command.getClass().getSimpleName() + act + " | " + e.description);
        });
        HarnessInstance inst = service.runTask("AskAi", args.length > 0 ? args[0] : "7+8 unf 5*4");
        System.out.println("root status=" + inst.getRoot().getStatus());
        System.out.println("children of root: " + inst.getRoot().getChildren().size());
        for (var c : inst.getRoot().getChildren()) {
            System.out.println("  child: " + c.getTitle() + " status=" + c.getStatus() + " children=" + c.getChildren().size());
        }
    }
}
