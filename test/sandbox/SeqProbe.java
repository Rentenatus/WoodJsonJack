import de.jare.harness.HarnessService;
import java.nio.file.*;

public class SeqProbe {
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("seqprobe");
        HarnessService service = new HarnessService(tmp.toFile(), null);
        service.addCommandListener(e -> {
            if (e.seq >= 44 && e.seq <= 50) {
                String la = "";
                if (e.command instanceof de.jare.harness.TaskCommands.AppendCalcCall acc) {
                    de.jare.harness.LoopAction a = acc.res().getLoopAction();
                    la = " loopAction=" + (a == null ? "null" : a.flow() + ":" + a.getClass().getSimpleName());
                }
                System.out.println("#" + e.seq + " " + e.command.getClass().getSimpleName() + la + " | " + e.description);
            }
        });
        service.runTask("AskAi", "wie viel ist 2+2 und 3+3?");
    }
}
