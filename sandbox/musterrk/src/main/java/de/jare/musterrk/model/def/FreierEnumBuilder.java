/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model.def;

import de.jare.jsoncasted.model.JsonEnumTemplate;
import de.jare.jsoncasted.model.builder.JsonStringBuilder;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builder für frei modellierte Enums (ohne Java-Enumklasse): verhält sich wie ein String-Builder, liefert aber
 * {@link #permittedValues(JsonEnumTemplate[])} als literal→name-Map aus dem valuesArray — so landet das Enum als
 * permittedValues im Descriptor und ist im wjj-Modell-Editor frei editierbar.
 *
 * @author Janusch Rentenatus
 */
public class FreierEnumBuilder extends JsonStringBuilder {

    @Override
    public Map<String, String> permittedValues(JsonEnumTemplate[] valuesArray) {
        if (valuesArray == null) {
            return null;
        }
        final Map<String, String> ret = new LinkedHashMap<>();
        for (JsonEnumTemplate val : valuesArray) {
            ret.put(val.getLiteral(), val.getName());
        }
        return ret;
    }
}
