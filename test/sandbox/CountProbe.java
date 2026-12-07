import de.jare.harness.HarnessService;
import java.nio.file.*;

public class CountProbe {
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("countprobe");
        HarnessService service = new HarnessService(tmp.toFile(), null);
        for (String p : args) {
            System.out.println("### " + p);
            service.runTask("AskAi", p);
        }
    }
}
