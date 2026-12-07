import de.jare.harness.HarnessService;
import de.jare.harness.HarnessInstance;
import java.io.File;
import java.nio.file.*;

public class AppChainProbe {
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("probeproj");
        File projectDir = tmp.toFile();
        HarnessService service = new HarnessService(projectDir, null);

        // exactly like KIAssistantPanel.installHarnessOrators + controller registration
        final int[] cmdCount = {0};
        final int[] respCount = {0};
        java.util.function.Consumer<de.jare.harness.memory.CommandHistory.Entry> cmdL = e -> {
            cmdCount[0]++;
            String act = "null";
            if (e.command instanceof de.jare.harness.TaskCommands.AppendCalcCall acc) {
                de.jare.harness.LoopAction la = acc.res().getLoopAction();
                act = la == null ? "null" : la.flow() + " " + la.getClass().getSimpleName();
            }
            System.out.println("CMD #" + e.seq + " " + e.command.getClass().getSimpleName()
                + " | loop=" + e.loopId + "/" + e.loopItemId + "/" + e.trigger
                + " | action=" + act + " | desc=" + e.description);
        };
        java.util.function.Consumer<de.jare.harness.memory.WorkResponse> respL = r -> {
            respCount[0]++;
            System.out.println("RESP status=" + r.getStatus() + " text=" + r.getText());
        };
        service.addCommandListener(cmdL);
        service.addResponseListener(respL);

        System.out.println("== run AskAi ==");
        HarnessInstance inst = service.runTask("AskAi", "wie viel ist 2+2 und 3+3?");
        System.out.println("== run finished, root status=" + inst.getRoot().getStatus()
            + " score=" + inst.getRoot().getScore());
        System.out.println("cmdEvents=" + cmdCount[0] + " respEvents=" + respCount[0]);
        de.jare.harness.memory.MemoryQuest mq = service.getLastMemoryQuest();
        System.out.println("history size=" + (mq == null ? -1 : mq.getCommandHistory().size()));
        System.out.println("workResponse status=" + (mq == null ? "?" : mq.getWorkResponse().getStatus())
            + " text=" + (mq == null ? "?" : mq.getWorkResponse().getText()));
    }
}
