/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.BundleDuplicator;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;

/**
 * The bundle duplicate dialog (feature: bundle duplicate): a table listing the bundle main and all
 * its resources - copy checkbox (the main row is locked), old resource name, editable new name and
 * editable new full path. "Duplicate" validates the rows ({@link BundleDuplicateTableModel#validate()})
 * and returns the edited entries; the caller runs {@link BundleDuplicator#duplicate} with them.
 *
 * @author Janusch Rentenatus
 */
public class BundleDuplicateDialog extends JDialog {

    private final BundleDuplicateTableModel model;
    private List<BundleDuplicator.Entry> result;

    private BundleDuplicateDialog(Component parent, List<BundleDuplicator.Entry> plan) {
        super(javax.swing.SwingUtilities.getWindowAncestor(parent), "Duplicate bundle", ModalityType.APPLICATION_MODAL);
        this.model = BundleDuplicateTableModel.fromPlan(plan);

        final JTable table = new JTable(model);
        table.setFillsViewportHeight(true);
        table.getColumnModel().getColumn(BundleDuplicateTableModel.COL_COPY).setPreferredWidth(50);
        table.getColumnModel().getColumn(BundleDuplicateTableModel.COL_RESOURCE).setPreferredWidth(140);
        table.getColumnModel().getColumn(BundleDuplicateTableModel.COL_NEW_NAME).setPreferredWidth(160);
        table.getColumnModel().getColumn(BundleDuplicateTableModel.COL_NEW_PATH).setPreferredWidth(420);

        final JButton duplicateButton = new JButton("Duplicate");
        duplicateButton.addActionListener(e -> onDuplicate());
        final JButton cancelButton = new JButton("Cancel");
        cancelButton.addActionListener(e -> {
            result = null;
            dispose();
        });
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancelButton);
        buttons.add(duplicateButton);

        final JPanel content = new JPanel(new BorderLayout(8, 8));
        content.add(new JLabel("Copy the bundle resources to new files; references inside the copies are adjusted to the new names/paths."),
                BorderLayout.NORTH);
        content.add(new JScrollPane(table), BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        setSize(900, 320);
        setLocationRelativeTo(parent);
        getRootPane().setDefaultButton(duplicateButton);
    }

    private void onDuplicate() {
        final String error = model.validate();
        if (error != null) {
            JOptionPane.showMessageDialog(this, error, "Duplicate bundle", JOptionPane.WARNING_MESSAGE);
            return;
        }
        result = model.toEntries();
        dispose();
    }

    /**
     * Shows the duplicate dialog for the given source bundle.
     *
     * @param parent the parent component (window) for modality and placement
     * @param plan the duplicate plan of the source bundle ({@link BundleDuplicator#plan})
     * @return the edited entries, or null when cancelled
     */
    public static List<BundleDuplicator.Entry> showDialog(Component parent, List<BundleDuplicator.Entry> plan) {
        final BundleDuplicateDialog dialog = new BundleDuplicateDialog(parent, plan);
        dialog.setVisible(true);
        return dialog.result;
    }

    /**
     * Headless entry for tests: builds the dialog's model from a plan without showing anything.
     *
     * @param plan the duplicate plan
     * @return the table model
     */
    public static BundleDuplicateTableModel modelOf(List<BundleDuplicator.Entry> plan) {
        return BundleDuplicateTableModel.fromPlan(plan);
    }

    /**
     * Finds the main entry of an edited plan (the duplicate needs its new path to open the copy).
     *
     * @param entries the edited entries
     * @return the main entry, or null
     */
    public static BundleDuplicator.Entry mainEntryOf(List<BundleDuplicator.Entry> entries) {
        for (BundleDuplicator.Entry e : entries) {
            if (e.main()) {
                return e;
            }
        }
        return null;
    }

}
