/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree;

import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditTree;
import java.io.File;

/**
 * Shared helpers for the wjj editor tests (previously copied into every test class): waiting for the asynchronous
 * on-the-fly parser to settle, locating test assets below test_assets, and finding child nodes by name.
 *
 * @author Janusch Rentenatus
 */
public final class EditTreeTestSupport {

    private EditTreeTestSupport() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Waits until the edit tree's parse queue and pending nodes are empty (the on-the-fly parser works
     * asynchronously; tests must not read resolved state before it settled).
     *
     * @param tree the edit tree
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError when the parser does not settle within the timeout
     */
    public static void waitForParser(EditTree tree) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (tree.getParseQueue().isEmpty() && tree.getPendingNodes().isEmpty()) {
                Thread.sleep(150);
                if (tree.getParseQueue().isEmpty() && tree.getPendingNodes().isEmpty()) {
                    return;
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Parser did not settle within the timeout");
    }

    /**
     * Locates a test asset below {@code test_assets/assets/parse/}, walking up from the working directory
     * (the suite may run from the repo root or from test_assets).
     *
     * @param fileName the file name
     * @return the asset file
     * @throws AssertionError when the asset is not found
     */
    public static File findAsset(String fileName) {
        File dir = new File(System.getProperty("user.dir"));
        for (int i = 0; i < 4 && dir != null; i++) {
            File candidate = new File(dir, "test_assets/assets/parse/" + fileName);
            if (candidate.exists()) {
                return candidate;
            }
            dir = dir.getParentFile();
        }
        throw new AssertionError("Test asset not found: test_assets/assets/parse/" + fileName
                + " (working dir: " + System.getProperty("user.dir") + ")");
    }

    /**
     * Finds the direct child property of a node by name.
     *
     * @param parent the parent node
     * @param name the property name
     * @return the property, or null
     */
    public static EditNodeProperty childProperty(EditNode parent, String name) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            if (parent.getChildAt(i) instanceof EditNodeProperty prop && name.equals(prop.getName())) {
                return prop;
            }
        }
        return null;
    }

    /**
     * Finds the direct child of a node by name (any node kind).
     *
     * @param parent the parent node
     * @param name the child name
     * @return the child as EditNodeAbstract, or null
     */
    public static EditNodeAbstract findChild(EditNode parent, String name) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            if (parent.getChildAt(i).getName().equals(name)) {
                return (EditNodeAbstract) parent.getChildAt(i);
            }
        }
        return null;
    }
}
