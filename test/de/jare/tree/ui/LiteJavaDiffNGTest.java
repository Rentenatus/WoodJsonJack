/* <copyright>
 * Copyright (C) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.javaparser.lite.JavaLiteParserService;
import de.jare.javaparser.lite.LiteCompilationUnit;
import de.jare.jsoncasted.editor.core.EditTree;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * Tests of the lite-Java → wjj-diff-view bridge (wjj docs/concepts/generator-as-model.md §6.2): a lite
 * parse tree serializes through its definition model to JSON and converts to an {@link EditTree}, so the
 * existing {@link DiffViewController} can show two Java classes side by side.
 *
 * @author Janusch Rentenatus
 */
public class LiteJavaDiffNGTest {

    @Test
    public void liteUnitConvertsToEditTree() throws Exception {
        final LiteCompilationUnit unit = JavaLiteParserService.parse("""
                package de.jare.demo;
                public class Calc {
                    public int basis() {
                        return 1;
                    }
                }
                """);
        final EditTree tree = LiteJavaDiff.editTreeOf(unit, "Calc");
        assertNotNull(tree);
        assertNotNull(tree.getRoot());
    }

    @Test
    public void liteJavaFileConvertsToEditTree() throws Exception {
        final java.nio.file.Path f = java.nio.file.Files.createTempFile("LiteJavaDiff", ".java");
        java.nio.file.Files.writeString(f, "public class A {\n    private int x;\n}\n");
        final EditTree tree = LiteJavaDiff.editTreeOfFile(f, "A");
        assertNotNull(tree.getRoot());
        java.nio.file.Files.deleteIfExists(f);
    }

    @Test
    public void nullArgumentsAreSafe() throws Exception {
        LiteJavaDiff.openDiff(null, null, null, "a", "b"); // no-op, no exception
    }
}
