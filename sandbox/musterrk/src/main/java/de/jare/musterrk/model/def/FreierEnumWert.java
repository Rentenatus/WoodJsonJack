/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model.def;

import de.jare.jsoncasted.model.JsonEnumTemplate;

/**
 * Ein frei modellierter Enum-Wert ohne Java-Enumklasse: nur Name (Konstantenname) und Literal (String im JSON).
 * Damit lassen sich Enums direkt im Modell bzw. im wjj-Modell-Editor definieren (permittedValues als Map).
 *
 * @author Janusch Rentenatus
 */
public final class FreierEnumWert implements JsonEnumTemplate {

    private final String name;
    private final String literal;

    /**
     * Creates a free enum value.
     *
     * @param name the constant name (value of the permittedValues map).
     * @param literal the literal string used in JSON (key of the permittedValues map).
     */
    public FreierEnumWert(String name, String literal) {
        this.name = name;
        this.literal = literal;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getLiteral() {
        return literal;
    }

    @Override
    public String toString() {
        return literal + "->" + name;
    }
}
