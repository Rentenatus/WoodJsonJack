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
 * Root des Seed-Modells. Im Modell RkSeed ist fast jeder Typ PUBLIC, d. h. exportierbar und per woodId
 * referenzierbar.
 *
 * @author Janusch Rentenatus
 */
public class RkSeed {

    private String seedName;
    private String seedVersion;
    private String tarifArt;
    private TarifRechner rechner;
    private Bearbeitung bearbeitung;

    public RkSeed() {
    }

    public String getSeedName() {
        return seedName;
    }

    public void setSeedName(String seedName) {
        this.seedName = seedName;
    }

    public String getSeedVersion() {
        return seedVersion;
    }

    public void setSeedVersion(String seedVersion) {
        this.seedVersion = seedVersion;
    }

    public String getTarifArt() {
        return tarifArt;
    }

    public void setTarifArt(String tarifArt) {
        this.tarifArt = tarifArt;
    }

    public TarifRechner getRechner() {
        return rechner;
    }

    public void setRechner(TarifRechner rechner) {
        this.rechner = rechner;
    }

    public Bearbeitung getBearbeitung() {
        return bearbeitung;
    }

    public void setBearbeitung(Bearbeitung bearbeitung) {
        this.bearbeitung = bearbeitung;
    }
}
