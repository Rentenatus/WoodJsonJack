/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.gen.engine.GenRunReport;
import de.jare.jsoncasted.gen.engine.GenService;
import de.jare.tree.ui.WoodWindow;
import de.jare.tree.ui.harness.HarnessController;
import java.awt.Font;
import java.io.File;
import javax.swing.JCheckBox;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;

/**
 * wjj UI entry point for a generator run over one bundle (feature/generator-run-ui,
 * docs/concepts/generator-as-model.md §6.3/§6.4): builds the {@link GenService.GenOptions}
 * below the bundle dir, wires the harness merge agent as composition root
 * ({@link HarnessController#installMergeAgent}, idempotent) and runs {@link GenService#runGen}
 * on a background thread. The combined {@link GenRunReport} is shown as a scrollable summary;
 * validation ERRORs and engine failures surface through the error dialog. Triggered from the
 * project sidebar's bundle popup and from the Bundle menu (active bundle).
 *
 * @author Janusch Rentenatus
 */
public final class GeneratorRunAction {

    private GeneratorRunAction() {
    }

    /**
     * Asks for confirmation (with the agentMerge checkbox) and starts the run for the given
     * bundle folder.
     *
     * @param window      the main window (dialog parent, error dialogs)
     * @param projectRoot the open project root (contains .wood/project.json)
     * @param bundleDir   the bundle folder (contains .woodbundle.json)
     */
    public static void runForBundle(WoodWindow window, File projectRoot, File bundleDir) {
        if (window == null || projectRoot == null) {
            if (window != null) {
                window.showErrorDialog("No project is open - open a project first.");
            }
            return;
        }
        if (bundleDir == null || !new File(bundleDir, ".woodbundle.json").isFile()) {
            window.showErrorDialog("Not a bundle folder (no .woodbundle.json): " + bundleDir);
            return;
        }
        final JCheckBox agentBox = new JCheckBox(
                "Resolve OPEN merge conflicts with the harness agent (agentMerge, LLM)", true);
        agentBox.setToolTipText("Without it, OPEN conflicts fall back to keep-user and are only reported");
        final int choice = JOptionPane.showConfirmDialog(window,
                new Object[]{"Run the generator for bundle\n" + bundleDir.getName() + "\n\n"
                        + "M2 artifacts are written to target/generated-sources/jsoncasted (OVERWRITE),\n"
                        + "M1a artifacts are merged into src/main/java (sidecar .gen, structured 3-way).", agentBox},
                "Generate from bundle", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        final boolean agentMerge = agentBox.isSelected();
        // composition root: wjj installs the harness agent into the jc MergeEngine SPI once per project
        HarnessController.installMergeAgent(projectRoot);
        final GenService.GenOptions options = new GenService.GenOptions(
                bundleDir.toPath(), projectRoot,
                new File(bundleDir, "target/generated-sources/jsoncasted"),
                new File(bundleDir, "src/main/java"),
                new File(bundleDir, ".gen"),
                "UTF-8", true, agentMerge, null);
        final String bundleName = bundleDir.getName();
        new SwingWorker<GenRunReport, Void>() {
            @Override
            protected GenRunReport doInBackground() throws Exception {
                return GenService.runGen(options);
            }

            @Override
            protected void done() {
                try {
                    showReport(window, bundleName, get());
                } catch (Exception e) {
                    final Throwable cause = e.getCause() != null ? e.getCause() : e;
                    window.showErrorDialog("Generator run failed: " + cause.getMessage());
                }
            }
        }.execute();
    }

    /** Renders the run report as a readable per-file summary in a scrollable dialog. */
    private static void showReport(WoodWindow window, String bundleName, GenRunReport report) {
        final StringBuilder sb = new StringBuilder();
        int ok = 0, created = 0, additive = 0, agent = 0, errors = 0;
        for (GenRunReport.FileReport f : report.getFiles()) {
            sb.append(String.format("%-11s %-7s %s%n", f.getStatus(), f.getMode(), f.getRelativePath()));
            if (f.getConflicts() != null) {
                for (String c : f.getConflicts()) {
                    sb.append("    conflict: ").append(c).append('\n');
                }
            }
            if (f.getNote() != null && !f.getNote().isBlank()) {
                sb.append("    note: ").append(f.getNote()).append('\n');
            }
            switch (f.getStatus()) {
                case OK -> ok++;
                case CREATED -> created++;
                case OK_ADDITIVE -> additive++;
                case OK_AGENT -> agent++;
                case ERROR -> errors++;
            }
        }
        sb.append('\n').append("files: ").append(report.getFiles().size())
                .append("  ok: ").append(ok)
                .append("  created: ").append(created)
                .append("  additive: ").append(additive)
                .append("  agent: ").append(agent)
                .append("  errors: ").append(errors);
        final JTextArea area = new JTextArea(sb.toString());
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setCaretPosition(0);
        final JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new java.awt.Dimension(720, 360));
        JOptionPane.showMessageDialog(window, scroll,
                "Generator run — " + bundleName + (errors > 0 ? " (WITH ERRORS)" : ""),
                errors > 0 ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }
}
