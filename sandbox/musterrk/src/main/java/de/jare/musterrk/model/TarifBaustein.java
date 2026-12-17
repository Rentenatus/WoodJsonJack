/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model;

/**
 * Interner Baustein eines Tarifs. Im Modell Tarif PROTECTED (Default) — er wird beim Import in andere Modelle
 * höchstens als DEEP_EXTERNAL mitgeführt, nie als PUBLIC exportiert.
 *
 * @author Janusch Rentenatus
 */
public class TarifBaustein {

    private String kode;
    private double preis;

    public TarifBaustein() {
    }

    public String getKode() {
        return kode;
    }

    public void setKode(String kode) {
        this.kode = kode;
    }

    public double getPreis() {
        return preis;
    }

    public void setPreis(double preis) {
        this.preis = preis;
    }
}
