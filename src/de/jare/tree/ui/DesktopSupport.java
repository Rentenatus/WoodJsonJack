/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import java.awt.Component;
import java.awt.Desktop;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import javax.swing.JOptionPane;

/**
 * The two explorer helpers of the bundle/item menus and popup menus: <b>Copy as Path</b> puts
 * the physical path of a bundle folder or item file on the system clipboard, <b>Show in
 * Explorer</b> opens its location in the desktop's file manager.
 *
 * @author Janusch Rentenatus
 */
public final class DesktopSupport {

    private DesktopSupport() {
        // static helpers - no instances
    }

    /**
     * "Copy as Path": the absolute path of the file or folder goes to the system clipboard.
     *
     * @param parent the parent component for the warning dialog, may be null
     * @param file the bundle folder or item file, null warns instead of copying
     */
    public static void copyAsPath(Component parent, File file) {
        if (file == null) {
            JOptionPane.showMessageDialog(parent, "This node has no physical location to copy.",
                    "Copy as Path", JOptionPane.WARNING_MESSAGE);
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(file.getAbsolutePath()), null);
    }

    /**
     * "Show in Explorer": opens the file's folder (or the folder itself) in the desktop's file
     * manager, preferring the select-the-file action when the platform supports it.
     *
     * @param parent the parent component for the error dialog, may be null
     * @param file the bundle folder or item file, null warns instead of opening
     */
    public static void showInExplorer(Component parent, File file) {
        if (file == null) {
            JOptionPane.showMessageDialog(parent, "This node has no physical location to show.",
                    "Show in Explorer", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            final File location = file.isDirectory() ? file : file.getParentFile();
            if (Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR)) {
                Desktop.getDesktop().browseFileDirectory(location);
            } else {
                Desktop.getDesktop().open(location);
            }
        } catch (IOException | SecurityException ex) {
            JOptionPane.showMessageDialog(parent, "Could not show in explorer: " + ex.getMessage(),
                    "Show in Explorer", JOptionPane.ERROR_MESSAGE);
        }
    }

}
