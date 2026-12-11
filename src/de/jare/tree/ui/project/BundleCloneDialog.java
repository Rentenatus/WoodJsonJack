/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui.project;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.ButtonGroup;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;

/**
 * The clone dialog (concept: docs/concepts/CONCEPT_ProjectView.md, section 5 - implementation plan phase 6):
 * shows the source, the destination and the two copy modes with their effects; the target name is
 * editable (default: the sibling convention's first candidate) and the preview follows mode and
 * name live. Cloning executes through the caller's action - the dialog holds no io of its own.
 *
 * @author Janusch Rentenatus
 */
public class BundleCloneDialog extends JDialog {

    /**
     * The clone mode chosen in the dialog.
     */
    public enum Mode {
        DEEP, SHALLOW, MIXED
    }

    /**
     * The clone execution callback: source folder, mode, the desired target folder name and -
     * in the mixed mode - the per-item deep relocations (external file -> new plain name).
     */
    public interface CloneHandler {

        /**
         * @param source the source bundle folder
         * @param mode the chosen clone mode
         * @param targetName the desired target folder name as typed, null/blank for the sibling
         * convention's first free name
         * @param deepRelocations mixed mode only: external file -> new plain name in the clone
         */
        void onClone(File source, Mode mode, String targetName, Map<File, String> deepRelocations);
    }

    private final File sourceFolder;
    private final CloneHandler onClone;
    private final JRadioButton deepButton;
    private final JRadioButton shallowButton;
    private final JRadioButton mixedButton;
    private final JLabel targetLabel;
    private final JTextField targetField;
    private final JPanel centerCards;
    private final JTextArea previewArea;
    private final MixedModel mixedModel;
    private final JButton cloneButton;
    private boolean targetEdited;

    /**
     * Shows the clone dialog for the given bundle folder.
     *
     * @param parentWindow the window the dialog belongs to (modal anchor).
     * @param sourceFolder the bundle folder to clone.
     * @param onClone executes the clone (source folder, mode, target name) - called on the Clone
     * button; the dialog closes itself right after and holds no state of the io.
     */
    public static void show(java.awt.Window parentWindow, File sourceFolder,
            CloneHandler onClone) {
        BundleCloneDialog dialog = new BundleCloneDialog(parentWindow, sourceFolder, onClone);
        dialog.setVisible(true);
    }

    private BundleCloneDialog(java.awt.Window parentWindow, File sourceFolder,
            CloneHandler onClone) {
        super(parentWindow, "Clone bundle", ModalityType.APPLICATION_MODAL);
        this.sourceFolder = sourceFolder;
        this.onClone = onClone;
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(4, 8, 2, 8);

        form.add(new JLabel("Source bundle:"), gbc);
        gbc.gridx = 1;
        form.add(new JLabel(sourceFolder.getAbsolutePath()), gbc);

        gbc.gridx = 0;
        gbc.gridy++;
        form.add(new JLabel("Destination:"), gbc);
        gbc.gridx = 1;
        targetLabel = new JLabel();
        form.add(targetLabel, gbc);

        // the rename extra: the target name is editable, the default is the sibling convention's
        // first candidate - an untouched field keeps the auto-chaining, an edited name is used
        // as typed and refused when taken
        gbc.gridx = 0;
        gbc.gridy++;
        form.add(new JLabel("Target name:"), gbc);
        gbc.gridx = 1;
        targetField = new JTextField(sourceFolder.getName() + BundleClonePlanner.COPY_SUFFIX, 30);
        form.add(targetField, gbc);
        targetField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                targetEdited = true;
                updatePreview();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                targetEdited = true;
                updatePreview();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                targetEdited = true;
                updatePreview();
            }
        });

        gbc.gridx = 0;
        gbc.gridy++;
        gbc.gridwidth = 2;
        deepButton = new JRadioButton("Deep copy (default) - linked files are copied into the clone");
        deepButton.setSelected(true);
        form.add(deepButton, gbc);

        gbc.gridy++;
        shallowButton = new JRadioButton("Shallow copy - linked files stay referenced in place (except the main file, always copied)");
        form.add(shallowButton, gbc);

        gbc.gridy++;
        mixedButton = new JRadioButton("Mixed copy - choose deep/shallow per item in the table");
        form.add(mixedButton, gbc);

        ButtonGroup modes = new ButtonGroup();
        modes.add(deepButton);
        modes.add(shallowButton);
        modes.add(mixedButton);

        gbc.gridy++;
        gbc.weightx = 1.0;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        previewArea = new JTextArea(8, 60);
        previewArea.setEditable(false);
        mixedModel = buildMixedModel();
        centerCards = new JPanel(new CardLayout());
        centerCards.add(previewArea, "preview");
        if (mixedModel != null) {
            final JTable table = new JTable(mixedModel);
            table.getColumnModel().getColumn(2)
                    .setCellEditor(new DefaultCellEditor(new JComboBox<>(new String[]{"Deep", "Shallow"})));
            table.setRowHeight(24);
            centerCards.add(new JScrollPane(table), "table");
        }
        form.add(centerCards, gbc);

        deepButton.addActionListener(e -> updatePreview());
        shallowButton.addActionListener(e -> updatePreview());
        mixedButton.addActionListener(e -> updatePreview());

        cloneButton = new JButton("Clone");
        cloneButton.addActionListener(e -> {
            final Mode mode = mixedButton.isSelected() ? Mode.MIXED
                    : deepButton.isSelected() ? Mode.DEEP : Mode.SHALLOW;
            final String targetName = mode == Mode.MIXED ? mixedModel.targetName()
                    : targetEdited ? targetField.getText().trim() : null;
            final Map<File, String> relocs = mode == Mode.MIXED ? mixedModel.deepRelocations() : Map.of();
            dispose();
            onClone.onClone(sourceFolder, mode, targetName, relocs);
        });
        JButton cancelButton = new JButton("Cancel");
        cancelButton.addActionListener(e -> dispose());
        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttonRow.add(cancelButton);
        buttonRow.add(cloneButton);

        add(form, BorderLayout.CENTER);
        add(buttonRow, BorderLayout.SOUTH);
        // the first preview only after cloneButton exists - updatePreview() toggles it
        updatePreview();
        pack();
        setLocationRelativeTo(parentWindow);
    }

    private void updatePreview() {
        final CardLayout cards = (CardLayout) centerCards.getLayout();
        if (mixedButton.isSelected() && mixedModel != null) {
            // the table's bundle row carries the target name - sync the field into row 0
            mixedModel.setTargetName(targetField.getText().trim());
            cards.show(centerCards, "table");
            final String name = mixedModel.targetName();
            final File parent = sourceFolder.getParentFile();
            final File target = name.isBlank() || parent == null ? null : new File(parent, name);
            targetLabel.setText(target != null ? target.getAbsolutePath() : "-");
            cloneButton.setEnabled(target != null && !target.exists());
            return;
        }
        cards.show(centerCards, "preview");
        final String desired = targetEdited ? targetField.getText().trim() : null;
        final boolean deep = deepButton.isSelected();
        BundleClonePlanner.ClonePlan plan = BundleClonePlanner.plan(sourceFolder, deep, desired);
        targetLabel.setText(plan.getTargetFolder() != null
                ? plan.getTargetFolder().getAbsolutePath() : "-");
        StringBuilder text = new StringBuilder();
        if (plan.isRefused()) {
            text.append("Refused: ").append(plan.refusalReason()).append('\n');
            cloneButton.setEnabled(false);
        } else {
            for (String note : plan.getNotes()) {
                text.append("- ").append(note).append('\n');
            }
            cloneButton.setEnabled(true);
        }
        previewArea.setText(text.toString());
    }

    /**
     * Builds the mixed mode's item table model; on an io error the mixed radio is disabled and
     * null returned - the deep/shallow modes stay usable.
     */
    private MixedModel buildMixedModel() {
        try {
            return new MixedModel(BundleClonePlanner.planItems(sourceFolder));
        } catch (IOException e) {
            mixedButton.setEnabled(false);
            mixedButton.setToolTipText("The bundle cannot be scanned: " + e.getMessage());
            return null;
        }
    }

    /**
     * The mixed mode's table model: one row per clone item - the bundle itself (row 0, carries the
     * target name), the main file (always deep), and every external provider with a free
     * deep/shallow choice. Columns: item, old name, mode, new name - the new name is editable
     * only on deep rows.
     */
    private class MixedModel extends AbstractTableModel {

        private final List<BundleClonePlanner.CloneItem> items;
        private final boolean[] deep;
        private final String[] newNames;

        MixedModel(List<BundleClonePlanner.CloneItem> items) {
            this.items = items;
            this.deep = new boolean[items.size()];
            this.newNames = new String[items.size()];
            for (int i = 0; i < items.size(); i++) {
                deep[i] = items.get(i).isForcedDeep();
                newNames[i] = items.get(i).getOldName();
            }
            if (!items.isEmpty()) {
                newNames[0] = targetField.getText().trim();
            }
        }

        @Override
        public int getRowCount() {
            return items.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int col) {
            return switch (col) {
                case 0 -> "Item";
                case 1 -> "Old name";
                case 2 -> "Mode";
                default -> "New name";
            };
        }

        @Override
        public Object getValueAt(int row, int col) {
            return switch (col) {
                case 0 -> items.get(row).getLabel();
                case 1 -> items.get(row).getOldName();
                case 2 -> deep[row] ? "Deep" : "Shallow";
                default -> newNames[row];
            };
        }

        @Override
        public boolean isCellEditable(int row, int col) {
            if (col == 2) {
                return !items.get(row).isForcedDeep();
            }
            return col == 3 && deep[row];
        }

        @Override
        public void setValueAt(Object value, int row, int col) {
            if (col == 2) {
                deep[row] = "Deep".equals(value);
                fireTableCellUpdated(row, 3);
            } else if (col == 3) {
                newNames[row] = String.valueOf(value);
                if (row == 0) {
                    targetField.setText(newNames[0]);
                    targetEdited = true;
                    updatePreview();
                    return;
                }
            }
            fireTableCellUpdated(row, col);
        }

        void setTargetName(String name) {
            if (!items.isEmpty()) {
                newNames[0] = name;
                fireTableCellUpdated(0, 3);
            }
        }

        String targetName() {
            return items.isEmpty() ? "" : newNames[0].trim();
        }

        /**
         * @return the mixed execution's relocations: every deep row with an external file,
         * external file -> new plain name
         */
        Map<File, String> deepRelocations() {
            final Map<File, String> out = new LinkedHashMap<>();
            for (int i = 0; i < items.size(); i++) {
                if (deep[i] && items.get(i).getExternal() != null) {
                    out.put(items.get(i).getExternal(), newNames[i]);
                }
            }
            return out;
        }
    }

}
