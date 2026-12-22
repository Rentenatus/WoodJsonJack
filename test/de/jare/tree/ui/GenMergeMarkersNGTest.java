/* <copyright>
 * Copyright (C) 2026, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.gen.OverwriteMode;
import de.jare.jsoncasted.gen.engine.GenRunReport;
import de.jare.jsoncasted.validation.core.Severity;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * Tests of the wjj marker rendering of a generator {@link GenRunReport} (wjj
 * docs/concepts/generator-as-model.md §6.3): rows carry the gen.merge.* codes with severities, and the
 * search-results view anchors on resolvable gen-partition nodes only.
 *
 * @author Janusch Rentenatus
 */
public class GenMergeMarkersNGTest {

    private static GenRunReport sampleReport() {
        final GenRunReport r = new GenRunReport();
        r.add(new GenRunReport.FileReport("de/jare/demo/Calc.java", OverwriteMode.MERGE,
                GenRunReport.Status.OK, List.of("BOTH_CHANGED T:class:Calc.M:calc() -> KEEP_USER"), true, ""));
        r.add(new GenRunReport.FileReport("de/jare/demo/Broken.java", OverwriteMode.MERGE,
                GenRunReport.Status.ERROR, List.of(), false, "theirs unparseable — skipped, old content kept"));
        r.add(new GenRunReport.FileReport("de/jare/demo/Kind.java", OverwriteMode.MERGE,
                GenRunReport.Status.OK_ADDITIVE, List.of(), true, "no sidecar — additive-only fallback"));
        return r;
    }

    @Test
    public void rowsForMapsStatusesToMarkerCodes() {
        final List<GenRunReport.MarkerEntry> rows = GenMergeMarkers.rowsFor(sampleReport());
        assertEquals(rows.size(), 3);
        assertTrue(rows.stream().anyMatch(m -> GenRunReport.GEN_MERGE_CONFLICT.equals(m.code())
                && m.severity() == Severity.WARNING && m.path().contains("Calc.java")));
        assertTrue(rows.stream().anyMatch(m -> GenRunReport.GEN_MERGE_ERROR.equals(m.code())
                && m.severity() == Severity.ERROR && m.path().contains("Broken.java")));
        assertTrue(rows.stream().anyMatch(m -> GenRunReport.GEN_MERGE_ADDITIVE.equals(m.code())
                && m.severity() == Severity.INFO && m.path().contains("Kind.java")));
    }

    @Test
    public void nullReportIsEmpty() {
        assertTrue(GenMergeMarkers.rowsFor(null).isEmpty());
    }

    @Test
    public void searchResultsAnchorOnlyOnResolvedPaths() {
        final GenRunReport r = sampleReport();
        // no path resolves (gen partition files not open): no rows, but never null
        final SearchResults results = GenMergeMarkers.toSearchResults(r, path -> null, null);
        assertNotNull(results);
        assertTrue(results.getItems() == null || results.getItems().isEmpty());
    }
}
