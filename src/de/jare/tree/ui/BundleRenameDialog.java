/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.BundleRenamer;
import de.jare.jsoncasted.editor.core.EditBundle;
import de.jare.jsoncasted.io.JsonParseException;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * The rename dialog for ONE bundle item (feature: bundle item rename): a combo of the renamable
 * provider synonyms (the main item is excluded - {@code this::}/{@code self::} stay), an editable
 * new name and an optional new full path (empty = the file stays where it is). On "Rename" the
 * caller runs {@link BundleRenamer#rename}, which rewrites all references in the bundle files and
 * relabels the open session.
 *
 * @author Janusch Rentenatus
 */
public class BundleRenameDialog extends JDialog {

    /**
     * The dialog's result.
     *
     * @param oldSynonym the renamed item
     * @param newSynonym the new name
     * @param newPath the new full path, or null to keep the file
     */
    public record Result(String oldSynonym, String newSynonym, String newPath) {
    }

    private final EditBundle bundle;
    private final JComboBox<String> itemBox;
    private final JTextField newNameField;
    private final JTextField newPathField;
    private Result result;

    private BundleRenameDialog(Component parent, EditBundle bundle) {
        super(javax.swing.SwingUtilities.getWindowAncestor(parent), "Rename bundle item",
                ModalityType.APPLICATION_MODAL);
        this.bundle = bundle;
        this.itemBox = new JComboBox<>(renameableItems(bundle).toArray(new String[0]));
        this.newNameField = new JTextField(20);
        this.newPathField = new JTextField(30);
        itemBox.addActionListener(e -> {
            final String sel = (String) itemBox.getSelectedItem();
            if (sel != null && newNameField.getText().isBlank()) {
                newNameField.setText(sel);
            }
        });
        if (itemBox.getItemCount() > 0) {
            newNameField.setText((String) itemBox.getItemAt(0));
        }

        final JPanel form = new JPanel(new GridLayout(3, 2, 8, 4));
        form.add(new JLabel("Item (resource):"));
        form.add(itemBox);
        form.add(new JLabel("New name:"));
        form.add(newNameField);
        form.add(new JLabel("New path (full, empty = keep):"));
        form.add(newPathField);

        final JButton renameButton = new JButton("Rename");
        renameButton.addActionListener(e -> onRename());
        final JButton cancelButton = new JButton("Cancel");
        cancelButton.addActionListener(e -> dispose());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancelButton);
        buttons.add(renameButton);

        final JPanel content = new JPanel(new BorderLayout(8, 8));
        content.add(new JLabel("Renames the item in all bundle files (references included) and in the open session."),
                BorderLayout.NORTH);
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        setSize(560, 200);
        setLocationRelativeTo(parent);
        getRootPane().setDefaultButton(renameButton);
    }

    private void onRename() {
        final String old = (String) itemBox.getSelectedItem();
        final String newName = newNameField.getText().trim();
        final String error = validate(bundle, old, newName);
        if (error != null) {
            JOptionPane.showMessageDialog(this, error, "Rename bundle item", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final String path = newPathField.getText().trim();
        result = new Result(old, newName, path.isEmpty() ? null : path);
        dispose();
    }

    /**
     * The renamable items of a bundle: all provider synonyms except the main item.
     *
     * @param bundle the open bundle, not null
     * @return the synonyms, possibly empty
     */
    public static List<String> renameableItems(EditBundle bundle) {
        final List<String> items = new ArrayList<>();
        try {
            final EditBundle b = bundle;
            final de.jare.jsoncasted.editor.core.EditTree main = b.getMainTree();
            for (String synonym : b.getAllSynonyms()) {
                final de.jare.jsoncasted.editor.core.EditTree tree = b.findBySynonym(synonym);
                if (tree != null && tree != main) {
                    items.add(synonym);
                }
            }
        } catch (JsonParseException ignored) {
            // open session has no cycle
        }
        return items;
    }

    /**
     * Validates a rename: the item exists, the new name is not blank and not taken.
     *
     * @param bundle the open bundle
     * @param oldSynonym the item to rename, or null
     * @param newSynonym the new name
     * @return the error message, or null when valid
     */
    public static String validate(EditBundle bundle, String oldSynonym, String newSynonym) {
        if (oldSynonym == null || oldSynonym.isBlank()) {
            return "No item selected";
        }
        if (newSynonym == null || newSynonym.isBlank()) {
            return "The new name must not be blank";
        }
        if (bundle.findBySynonym(oldSynonym) == null) {
            return "Unknown bundle item: " + oldSynonym;
        }
        if (!oldSynonym.equals(newSynonym) && bundle.findBySynonym(newSynonym) != null) {
            return "The name is already taken: " + newSynonym;
        }
        return null;
    }

    /**
     * Shows the rename dialog for the given bundle.
     *
     * @param parent the parent component (window)
     * @param bundle the open bundle
     * @return the rename result, or null when cancelled
     */
    public static Result showDialog(Component parent, EditBundle bundle) {
        final BundleRenameDialog dialog = new BundleRenameDialog(parent, bundle);
        dialog.setVisible(true);
        return dialog.result;
    }
}
