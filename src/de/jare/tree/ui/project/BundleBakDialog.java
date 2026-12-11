/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import de.jare.jsoncasted.project.ProjectFileService;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.WindowConstants;
import javax.swing.ListSelectionModel;

/**
 * The BAK stands of a bundle (concept docs/concepts/CONCEPT_ProjectImports.md, section 10): the list
 * of frozen bundle snapshots below {@code .wood/bak/<bundle>/} with the action "open as ISOLATED" - the
 * stand opens read-only in the legacy lane and never participates in the import wiring, it is a pure
 * look-up view (diff against the working tree via the diff mode of the open tabs).
 *
 * @author Janusch Rentenatus
 */
public class BundleBakDialog extends JDialog {

    private final File projectRoot;
    private final File bundleFolder;
    private final String bundleName;
    private final DefaultListModel<BundleBakStore.BakStand> model = new DefaultListModel<>();
    private final JList<BundleBakStore.BakStand> standList = new JList<>(model);
    private final Window parent;

    private BundleBakDialog(Window parent, File projectRoot, File bundleFolder, String bundleName) {
        super(parent, "BAK stands - " + bundleName, ModalityType.APPLICATION_MODAL);
        this.parent = parent;
        this.projectRoot = projectRoot;
        this.bundleFolder = bundleFolder;
        this.bundleName = bundleName;
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        standList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        standList.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value,
                    int index, boolean selected, boolean focus) {
                final SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                final BundleBakStore.BakStand stand = (BundleBakStore.BakStand) value;
                final String when = stand != null ? fmt.format(new Date(stand.getCreatedMillis())) : "?";
                final String files = stand != null ? String.valueOf(countFiles(stand.getFolder())) : "?";
                final String text = when + "   " + (stand != null ? stand.getHash() : "")
                        + "   (" + files + " files)";
                return super.getListCellRendererComponent(list, text, index, selected, focus);
            }
        });

        JButton openIsolated = new JButton("Open as ISOLATED");
        openIsolated.setToolTipText("Opens the stand read-only in the legacy lane - no import wiring, look-up view only");
        openIsolated.addActionListener(e -> openSelectedAsIsolated());
        JButton snapshot = new JButton("Snapshot now");
        snapshot.setToolTipText("Freezes the current bundle state as a new BAK stand (unchanged content reuses the existing stand)");
        snapshot.addActionListener(e -> snapshotNow());
        JButton closeButton = new JButton("Close");
        closeButton.addActionListener(e -> dispose());

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttonRow.add(snapshot);
        buttonRow.add(openIsolated);
        buttonRow.add(closeButton);

        JTextArea hint = new JTextArea("Stands are frozen bundle copies below .wood/bak/" + bundleName
                + "/ - open one as ISOLATED to look at an earlier state (read-only, not wired into imports).");
        hint.setEditable(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);

        add(hint, BorderLayout.NORTH);
        add(new JScrollPane(standList), BorderLayout.CENTER);
        add(buttonRow, BorderLayout.SOUTH);
        setSize(640, 360);
        setLocationRelativeTo(parent);
        reload();
    }

    private void reload() {
        model.clear();
        for (BundleBakStore.BakStand stand : BundleBakStore.stands(projectRoot, bundleName)) {
            model.addElement(stand);
        }
        if (!model.isEmpty()) {
            standList.setSelectedIndex(0);
        }
    }

    private void snapshotNow() {
        try {
            final File stand = BundleBakStore.snapshot(projectRoot, bundleFolder);
            reload();
            for (int i = 0; i < model.size(); i++) {
                if (model.get(i).getFolder().equals(stand)) {
                    standList.setSelectedIndex(i);
                    break;
                }
            }
        } catch (Exception ex) {
            javax.swing.JOptionPane.showMessageDialog(this,
                    "The snapshot failed:\n\n" + ex.getMessage(),
                    "Snapshot", javax.swing.JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openSelectedAsIsolated() {
        final BundleBakStore.BakStand stand = standList.getSelectedValue();
        if (stand == null) {
            return;
        }
        final File main = stand.getMainFile(new ProjectFileService());
        if (main == null || !main.isFile()) {
            javax.swing.JOptionPane.showMessageDialog(this,
                    "The stand has no readable main file.",
                    "Open as ISOLATED", javax.swing.JOptionPane.WARNING_MESSAGE);
            return;
        }
        dispose();
        // the isolated open: legacy lane, read-only, no resolver - see JackMainActions.loadJsonBundleIsolated
        ((de.jare.tree.ui.WoodWindow) parent).getMainActions().loadJsonBundleIsolated(main);
    }

    private static int countFiles(File folder) {
        final File[] entries = folder.listFiles();
        if (entries == null) {
            return 0;
        }
        int count = 0;
        for (File entry : entries) {
            count += entry.isDirectory() ? countFiles(entry) : 1;
        }
        return count;
    }

    /**
     * Shows the BAK stands dialog of the given bundle within the open project.
     *
     * @param parent the window the dialog belongs to (modal anchor), not null.
     * @param projectRoot the open project root (the BAK store's base), not null.
     * @param bundleFolder the bundle folder whose stands are listed, not null.
     */
    public static void show(Window parent, File projectRoot, File bundleFolder) {
        String bundleName = null;
        try {
            bundleName = new ProjectFileService().loadBundleDescriptor(bundleFolder).getName();
        } catch (Exception unreadable) {
            bundleName = null;
        }
        new BundleBakDialog(parent, projectRoot, bundleFolder,
                bundleName != null && !bundleName.isBlank() ? bundleName : bundleFolder.getName()).setVisible(true);
    }
}
