/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.editor.core.BundleDuplicator;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.table.AbstractTableModel;

/**
 * Table model of the bundle duplicate dialog: one row per resource of the source bundle - the copy
 * checkbox, the old name (resource synonym, read-only), the editable new name and the editable new
 * full path. The main row's checkbox is locked (the bundle main is always copied). {@link #toEntries()}
 * hands the edited rows back as {@link BundleDuplicator.Entry} list for the duplicate run.
 *
 * @author Janusch Rentenatus
 */
public class BundleDuplicateTableModel extends AbstractTableModel {

    public static final int COL_COPY = 0;
    public static final int COL_RESOURCE = 1;
    public static final int COL_NEW_NAME = 2;
    public static final int COL_NEW_PATH = 3;

    /**
     * One editable row.
     */
    public static final class Row {
        private boolean copy;
        private final boolean main;
        private final String synonym;
        private final String sourcePath;
        private String newName;
        private String newPath;

        Row(BundleDuplicator.Entry entry) {
            this.copy = entry.copy();
            this.main = entry.main();
            this.synonym = entry.synonym();
            this.sourcePath = entry.sourcePath();
            this.newName = entry.newName();
            this.newPath = entry.newPath();
        }

        public boolean isCopy() {
            return copy;
        }

        public boolean isMain() {
            return main;
        }

        public String getSynonym() {
            return synonym;
        }

        public String getNewName() {
            return newName;
        }

        public String getNewPath() {
            return newPath;
        }
    }

    private final List<Row> rows = new ArrayList<>();

    public BundleDuplicateTableModel(List<BundleDuplicator.Entry> plan) {
        for (BundleDuplicator.Entry entry : plan) {
            rows.add(new Row(entry));
        }
    }

    /**
     * Validates the edited rows: non-blank new names and paths, unique new names among the copied
     * rows, and the main row must be copied.
     *
     * @return the error message, or null when valid
     */
    public String validate() {
        final Set<String> names = new LinkedHashSet<>();
        for (Row row : rows) {
            if (row.main && !row.copy) {
                return "The bundle main file is always copied";
            }
            if (!row.copy) {
                continue;
            }
            if (row.newName == null || row.newName.isBlank()) {
                return "Empty new name for " + row.synonym;
            }
            if (row.newPath == null || row.newPath.isBlank()) {
                return "Empty new path for " + row.synonym;
            }
            if (!names.add(row.newName)) {
                return "Duplicate new name: " + row.newName;
            }
        }
        return null;
    }

    /**
     * @return the edited rows as duplicate plan entries
     */
    public List<BundleDuplicator.Entry> toEntries() {
        final List<BundleDuplicator.Entry> entries = new ArrayList<>(rows.size());
        for (Row row : rows) {
            entries.add(new BundleDuplicator.Entry(row.synonym, row.main,
                    row.sourcePath, row.newName, row.newPath, row.copy));
        }
        return entries;
    }

    /**
     * Creates a model from a duplicate plan.
     *
     * @param plan the plan entries, not null
     * @return the model
     */
    public static BundleDuplicateTableModel fromPlan(List<BundleDuplicator.Entry> plan) {
        return new BundleDuplicateTableModel(plan);
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return 4;
    }

    @Override
    public String getColumnName(int column) {
        return switch (column) {
            case COL_COPY -> "Copy";
            case COL_RESOURCE -> "Resource";
            case COL_NEW_NAME -> "New name";
            case COL_NEW_PATH -> "New path (full)";
            default -> "?";
        };
    }

    @Override
    public Class<?> getColumnClass(int column) {
        return column == COL_COPY ? Boolean.class : String.class;
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        if (columnIndex == COL_COPY) {
            return !rows.get(rowIndex).main;
        }
        return columnIndex == COL_NEW_NAME || columnIndex == COL_NEW_PATH;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        final Row row = rows.get(rowIndex);
        return switch (columnIndex) {
            case COL_COPY -> row.copy;
            case COL_RESOURCE -> (row.main ? "[main] " : "") + row.synonym;
            case COL_NEW_NAME -> row.newName;
            case COL_NEW_PATH -> row.newPath;
            default -> null;
        };
    }

    @Override
    public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
        final Row row = rows.get(rowIndex);
        switch (columnIndex) {
            case COL_COPY -> {
                if (!row.main) {
                    row.copy = Boolean.TRUE.equals(aValue);
                }
            }
            case COL_NEW_NAME -> row.newName = aValue == null ? "" : aValue.toString();
            case COL_NEW_PATH -> row.newPath = aValue == null ? "" : aValue.toString();
            default -> { }
        }
        fireTableCellUpdated(rowIndex, columnIndex);
    }
}
