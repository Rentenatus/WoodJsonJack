/* <copyright>
 * Copyright (C) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.javaparser.lite.JavaLiteParserService;
import de.jare.javaparser.lite.LiteCompilationUnit;
import de.jare.javaparser.lite.LiteParseModelDefinition;
import de.jare.jsoncasted.editor.core.EditTree;
import de.jare.jsoncasted.editor.core.JsonTreeConverter;
import de.jare.jsoncasted.io.JsonObjectWriter;
import de.jare.jsoncasted.io.parserservice.JsonParserService;
import de.jare.jsoncasted.io.JsonParseException;
import de.jare.jsoncasted.io.JsonWriteException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Opens the existing wjj diff view on Java lite trees (wjj docs/concepts/generator-as-model.md §6.2:
 * "diff the generated target file against the user-edited file"). The lite unit is serialized through
 * {@link LiteParseModelDefinition} to JSON and converted to an {@link EditTree} like any other resource,
 * so {@link DiffViewController} shows two Java classes side by side with the usual diff marks — no new
 * view. The merge decisions themselves do not need this (they run on signature keys in jc
 * {@code javaparser.lite.merge}); this is the display path, e.g. for a conflicted file of a run report.
 *
 * @author Janusch Rentenatus
 */
public final class LiteJavaDiff {

    private LiteJavaDiff() {
    }

    /** serializes a lite unit to JSON (via its definition model) and converts it to an edit tree. */
    public static EditTree editTreeOf(LiteCompilationUnit unit, String rootName) throws JsonParseException, JsonWriteException, IOException {
        final LiteParseModelDefinition def = LiteParseModelDefinition.INSTANCE;
        final String json = JsonObjectWriter.writeToString(unit, def, def.getRootClass());
        return JsonTreeConverter.convertRessourceToEditTree(
                JsonParserService.parse(json, JsonDebugLevel.SIMPLE), rootName);
    }

    /** parses a .java file and converts it to an edit tree. */
    public static EditTree editTreeOfFile(Path javaFile, String rootName) throws IOException, JsonParseException, JsonWriteException {
        return editTreeOf(JavaLiteParserService.parse(Files.readString(javaFile, StandardCharsets.UTF_8)), rootName);
    }

    /**
     * Opens the diff view (W2 comparison) on two lite units — e.g. generated ours vs. user-edited theirs,
     * or sidecar base vs. current file of a merge conflict.
     */
    public static void openDiff(DiffViewController controller, LiteCompilationUnit ours, LiteCompilationUnit theirs,
            String oursName, String theirsName) throws JsonParseException, JsonWriteException, IOException {
        if (controller == null || ours == null || theirs == null) {
            return;
        }
        final EditTree oursTree = editTreeOf(ours, oursName);
        final EditTree theirsTree = editTreeOf(theirs, theirsName);
        controller.open(oursTree, theirsTree.getRoot(), DiffViewController.Kind.W2);
    }
}
