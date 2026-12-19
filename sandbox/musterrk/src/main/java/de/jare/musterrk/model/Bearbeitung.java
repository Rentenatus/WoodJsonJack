/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model;

/**
 * Bearbeitung im Seed-Modell (PUBLIC). Trägt einen Bearbeitungszweck (frei modellierter Enum) und eine
 * Berechnung — diese werden später durch die Mathe-Kalkulatoren (de.jare.musterrk.math.calculator) durchgereicht.
 *
 * @author Janusch Rentenatus
 */
public class Bearbeitung {

    private String bearbeitungsZweck;
    private Berechnung berechnung;

    public Bearbeitung() {
    }

    public String getBearbeitungsZweck() {
        return bearbeitungsZweck;
    }

    public void setBearbeitungsZweck(String bearbeitungsZweck) {
        this.bearbeitungsZweck = bearbeitungsZweck;
    }

    public Berechnung getBerechnung() {
        return berechnung;
    }

    public void setBerechnung(Berechnung berechnung) {
        this.berechnung = berechnung;
    }
}
