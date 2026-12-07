package de.jare.tree.ui;

import de.jare.tree.ui.harness.HarnessController;
import java.io.File;
import java.nio.file.*;

public class FullChainProbe {
    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("probeproj2");
        File projectDir = tmp.toFile();

        // exactly like JackMainMenu constructor
        KIAssistantPanel panel = new KIAssistantPanel();
        HarnessController controller = new HarnessController(null);
        controller.setCommandReplyHandler(panel::appendOutput);
        panel.installHarnessOrators();
        controller.addCommandListener(panel.commandListener);
        controller.addResponseListener(panel.responseListener);
        panel.setThinkingHandler(prompt -> controller.runAskAi(projectDir, prompt));

        System.out.println("== runAskAi via controller ==");
        controller.runAskAi(projectDir, "wie viel ist 2+2 und 3+3?");
        // wait for the SwingWorker to finish
        for (int i = 0; i < 120; i++) {
            Thread.sleep(1000);
            String txt = panel.getOutputPane().getDocument().getText(0, panel.getOutputPane().getDocument().getLength());
            if (txt.contains("done:")) break;
        }
        Thread.sleep(1500); // let invokeLater flush
        javax.swing.SwingUtilities.invokeAndWait(() -> {});
        String txt = panel.getOutputPane().getDocument().getText(0, panel.getOutputPane().getDocument().getLength());
        System.out.println("== PANEL CONTENT START ==");
        System.out.println(txt);
        System.out.println("== PANEL CONTENT END ==");
        System.exit(0);
    }
}
