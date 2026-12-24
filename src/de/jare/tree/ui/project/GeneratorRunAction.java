/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.gen.engine.GenRunReport;
import de.jare.jsoncasted.gen.engine.GenService;
import de.jare.jsoncasted.gen.engine.GeneratorSets;
import de.jare.jsoncasted.project.BundleDescriptor;
import de.jare.jsoncasted.project.BundleImportResolver;
import de.jare.jsoncasted.project.GenRunProfile;
import de.jare.jsoncasted.project.ProjectFileService;
import de.jare.tree.ui.WoodWindow;
import de.jare.tree.ui.harness.HarnessController;
import java.awt.Font;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;

/**
 * wjj UI entry point for a parameterized generator run over one bundle (feature/generator-run-ui,
 * docs/concepts/generator-as-model.md §6.3/§6.4): the dialog offers the persisted run profiles of
 * the bundle descriptor ({@code genRuns[]}), the model descriptor file to generate from
 * (default: the bundle main's {@code _woodModel}) and the generator keys to run (default: all) —
 * mapped onto {@link GenService.GenOptions#modelFileName()}, {@code generatorKeyOverrides} and
 * {@code onlyKeys}. The last selection per bundle is remembered in
 * {@code <projectRoot>/.wood/genrun.properties} (local UI state, not committed). The harness merge
 * agent is wired as composition root ({@link HarnessController#installMergeAgent}, idempotent) and
 * {@link GenService#runGen} runs on a background thread; the combined {@link GenRunReport} is shown
 * as a scrollable summary. Triggered from the project sidebar's bundle popup and the Bundle menu.
 *
 * @author Janusch Rentenatus
 */
public final class GeneratorRunAction {

    private static final String STATE_FILE = ".wood/genrun.properties";

    private GeneratorRunAction() {
    }

    /** Dialog result: the selected run parameters. */
    private record Selection(String profile, String model, Set<String> keys, boolean agentMerge) {
    }

    /**
     * Shows the parameter dialog and starts the run for the given bundle folder.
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
        final Selection sel = showDialog(window, projectRoot, bundleDir);
        if (sel == null) {
            return; // cancelled
        }
        saveLastState(projectRoot, bundleDir, sel);
        // composition root: wjj installs the harness agent into the jc MergeEngine SPI once per project
        HarnessController.installMergeAgent(projectRoot);
        final Set<String> onlyKeys = sel.keys() == null ? null : new LinkedHashSet<>(sel.keys());
        final GenService.GenOptions options = new GenService.GenOptions(
                bundleDir.toPath(), projectRoot,
                new File(bundleDir, "target/generated-sources/jsoncasted"),
                new File(bundleDir, "src/main/java"),
                new File(bundleDir, ".gen"),
                "UTF-8", true, sel.agentMerge(), null,
                sel.model() == null || sel.model().isBlank() ? null : sel.model(),
                null, onlyKeys);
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

    // ------------------------------------------------------------------ dialog

    private static Selection showDialog(WoodWindow window, File projectRoot, File bundleDir) {
        final BundleDescriptor descriptor;
        final Set<String> availableKeys;
        final List<String> modelFiles;
        try {
            descriptor = new ProjectFileService().loadBundleDescriptor(bundleDir);
            availableKeys = new TreeSet<>(GeneratorSets
                    .loadForBundle(bundleDir.toPath(), new BundleImportResolver().forProject(projectRoot))
                    .setsByName().keySet());
            modelFiles = listModelFiles(bundleDir);
        } catch (Exception e) {
            window.showErrorDialog("Cannot read bundle/gen partition: " + e.getMessage());
            return null;
        }

        // profile dropdown: "(bundle default)" + genRuns[] names
        final List<GenRunProfile> profiles = descriptor.getGenRuns();
        final JComboBox<String> profileBox = new JComboBox<>();
        profileBox.addItem("(bundle default)");
        for (GenRunProfile p : profiles) {
            profileBox.addItem(p.getName());
        }
        // model dropdown: "(from bundle main)" + all *_model.json below the bundle
        final JComboBox<String> modelBox = new JComboBox<>();
        modelBox.addItem("(from bundle main)");
        for (String m : modelFiles) {
            modelBox.addItem(m);
        }
        // key checkboxes
        final List<JCheckBox> keyBoxes = new ArrayList<>();
        final JPanel keysPanel = new JPanel();
        keysPanel.setLayout(new BoxLayout(keysPanel, BoxLayout.Y_AXIS));
        for (String k : availableKeys) {
            final JCheckBox cb = new JCheckBox(k, true);
            keyBoxes.add(cb);
            keysPanel.add(cb);
        }
        if (keyBoxes.isEmpty()) {
            keysPanel.add(new JLabel("(no generator sets found in the bundle's gen partition)"));
        }
        final JScrollPane keysScroll = new JScrollPane(keysPanel);
        keysScroll.setBorder(BorderFactory.createTitledBorder("Generator keys to run (onlyKeys)"));
        final JCheckBox agentBox = new JCheckBox(
                "Resolve OPEN merge conflicts with the harness agent (agentMerge, LLM)", true);
        agentBox.setToolTipText("Without it, OPEN conflicts fall back to keep-user and are only reported");

        // restore last selection for this bundle
        final Properties last = loadLastState(projectRoot, bundleDir);
        if (last.getProperty("profile") != null) {
            profileBox.setSelectedItem(last.getProperty("profile"));
        }
        if (last.getProperty("model") != null) {
            modelBox.setSelectedItem(last.getProperty("model"));
        }
        if (last.getProperty("keys") != null) {
            final Set<String> saved = new LinkedHashSet<>(List.of(last.getProperty("keys").split(",")));
            for (JCheckBox cb : keyBoxes) {
                cb.setSelected(saved.contains(cb.getText()));
            }
        }
        agentBox.setSelected(!"false".equals(last.getProperty("agentMerge")));

        // selecting a profile fills model + keys from the profile
        profileBox.addActionListener(ev -> {
            final String name = (String) profileBox.getSelectedItem();
            final GenRunProfile p = descriptor.genRun("(bundle default)".equals(name) ? null : name);
            if (p == null) {
                return;
            }
            if (p.getModel() != null && !p.getModel().isBlank()) {
                modelBox.setSelectedItem(p.getModel());
            }
            if (p.getOnlyKeys() != null && !p.getOnlyKeys().isEmpty()) {
                for (JCheckBox cb : keyBoxes) {
                    cb.setSelected(p.getOnlyKeys().contains(cb.getText()));
                }
            }
            if (p.getAgentMerge() != null) {
                agentBox.setSelected(p.getAgentMerge());
            }
        });

        final JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.add(labeled("Run profile (.woodbundle.json genRuns[])", profileBox));
        panel.add(labeled("Model descriptor (_woodModel override)", modelBox));
        panel.add(keysScroll);
        panel.add(Box.createVerticalStrut(4));
        panel.add(agentBox);
        panel.add(Box.createVerticalStrut(4));
        panel.add(new JLabel("M2 artifacts: OVERWRITE to target/generated-sources/jsoncasted; "
                + "M1a: MERGE into src/main/java (sidecar .gen)."));

        final int choice = JOptionPane.showConfirmDialog(window, panel,
                "Generate from bundle " + bundleDir.getName(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return null;
        }
        final String profile = "(bundle default)".equals(profileBox.getSelectedItem())
                ? null : (String) profileBox.getSelectedItem();
        final String model = "(from bundle main)".equals(modelBox.getSelectedItem())
                ? null : (String) modelBox.getSelectedItem();
        final Set<String> keys = new LinkedHashSet<>();
        for (JCheckBox cb : keyBoxes) {
            if (cb.isSelected()) {
                keys.add(cb.getText());
            }
        }
        // all keys selected = no restriction (null), keeps the bundle-default behavior
        final Set<String> onlyKeys = keys.size() == keyBoxes.size() ? null : keys;
        return new Selection(profile, model, onlyKeys, agentBox.isSelected());
    }

    private static JPanel labeled(String text, java.awt.Component c) {
        final JPanel p = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
        p.add(new JLabel(text));
        p.add(c);
        return p;
    }

    /** All {@code *_model.json} files below the bundle dir, as relative slash paths. */
    private static List<String> listModelFiles(File bundleDir) {
        final List<String> out = new ArrayList<>();
        final Path base = bundleDir.toPath();
        try (Stream<Path> walk = Files.walk(base)) {
            walk.filter(Files::isRegularFile)
                    .map(base::relativize)
                    .map(Path::toString)
                    .map(s -> s.replace(File.separatorChar, '/'))
                    .filter(s -> s.endsWith("_model.json"))
                    .sorted()
                    .forEach(out::add);
        } catch (IOException e) {
            // best effort: the combo simply stays empty
        }
        return out;
    }

    // ------------------------------------------------------- last-state (local)

    private static Properties loadLastState(File projectRoot, File bundleDir) {
        final Properties p = new Properties();
        final File f = new File(projectRoot, STATE_FILE);
        if (f.isFile()) {
            try (FileInputStream in = new FileInputStream(f)) {
                p.load(in);
            } catch (IOException ignored) {
                // unreadable state = fresh dialog
            }
        }
        return p;
    }

    private static void saveLastState(File projectRoot, File bundleDir, Selection sel) {
        final File f = new File(projectRoot, STATE_FILE);
        final Properties p = new Properties();
        if (f.isFile()) {
            try (FileInputStream in = new FileInputStream(f)) {
                p.load(in);
            } catch (IOException ignored) {
                // overwrite with fresh state
            }
        }
        final StringBuilder v = new StringBuilder();
        if (sel.profile() != null) {
            v.append("profile=").append(sel.profile()).append('|');
        }
        if (sel.model() != null) {
            v.append("model=").append(sel.model()).append('|');
        }
        if (sel.keys() != null) {
            v.append("keys=").append(String.join(",", sel.keys())).append('|');
        }
        v.append("agentMerge=").append(sel.agentMerge());
        p.setProperty(bundleDir.getAbsolutePath(), v.toString());
        try (FileOutputStream out = new FileOutputStream(f)) {
            p.store(out, "wjj generator-run UI state (last selection per bundle) - local, not committed");
        } catch (IOException ignored) {
            // UI state is best effort
        }
    }

    // ------------------------------------------------------------------ report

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
