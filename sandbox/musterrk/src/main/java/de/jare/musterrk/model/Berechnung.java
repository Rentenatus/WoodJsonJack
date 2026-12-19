/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model;

/**
 * Berechnung im Seed-Modell (PUBLIC). Hat einen Zweck (frei modellierter Enum BearbeitungsZweck) als Feld;
 * die eigentliche Rechnung wird später über die Mathe-Kalkulatoren aufgeschlüsselt.
 *
 * @author Janusch Rentenatus
 */
public class Berechnung {

    private String zweck;

    public Berechnung() {
    }

    public String getZweck() {
        return zweck;
    }

    public void setZweck(String zweck) {
        this.zweck = zweck;
    }
}
