/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model;

import de.jare.musterrk.math.calculator.TarifRechner;

/**
 * Root des Tarif-Modells. PUBLIC, damit Produkt den Tarif importieren kann. Referenziert EXTERNAL-Typen aus dem
 * importierten RkSeed-Modell (TarifRechner, RkSeed).
 *
 * @author Janusch Rentenatus
 */
public class Tarif {

    private String tarifName;
    private String tarifArt;
    private TarifBaustein baustein;
    private TarifRechner rechner;
    private RkSeed seed;

    public Tarif() {
    }

    public String getTarifName() {
        return tarifName;
    }

    public void setTarifName(String tarifName) {
        this.tarifName = tarifName;
    }

    public String getTarifArt() {
        return tarifArt;
    }

    public void setTarifArt(String tarifArt) {
        this.tarifArt = tarifArt;
    }

    public TarifBaustein getBaustein() {
        return baustein;
    }

    public void setBaustein(TarifBaustein baustein) {
        this.baustein = baustein;
    }

    public TarifRechner getRechner() {
        return rechner;
    }

    public void setRechner(TarifRechner rechner) {
        this.rechner = rechner;
    }

    public RkSeed getSeed() {
        return seed;
    }

    public void setSeed(RkSeed seed) {
        this.seed = seed;
    }
}
