/*
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 */
package de.jare.tree.ui;

/**
 * Right pane modes of a {@link JackEditTreeContainer}, per tab
 * (concept docs/koncepts/CONCEPT_ModelView.md section 3).
 *
 * <p>DEPENDENCIES is the default (link-target viewer). DIFF and MODEL are overlay modes and
 * mutually exclusive: opening one closes the other. Closing MODEL restores the last mode -
 * when that was DIFF, the diff pair reopens (the remembered side stays marked in
 * {@link TreeDiffSides}).</p>
 *
 * @author Janusch Rentenatus
 */
public enum PaneMode {
    DEPENDENCIES,
    DIFF,
    MODEL
}
