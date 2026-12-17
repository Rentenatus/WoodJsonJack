/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model;

/**
 * Root des Produkt-Modells. PUBLIC. Importiert sowohl Tarif (EXTERNAL) als auch RkSeed (EXTERNAL) — das
 * Szenario "C kapselt B und kennt A direkt" aus dependent-models.md.
 *
 * @author Janusch Rentenatus
 */
public class Produkt {

    private String produktName;
    private String produktArt;
    private Tarif tarif;
    private RkSeed seed;
    private ProduktDetails details;

    public Produkt() {
    }

    public String getProduktName() {
        return produktName;
    }

    public void setProduktName(String produktName) {
        this.produktName = produktName;
    }

    public String getProduktArt() {
        return produktArt;
    }

    public void setProduktArt(String produktArt) {
        this.produktArt = produktArt;
    }

    public Tarif getTarif() {
        return tarif;
    }

    public void setTarif(Tarif tarif) {
        this.tarif = tarif;
    }

    public RkSeed getSeed() {
        return seed;
    }

    public void setSeed(RkSeed seed) {
        this.seed = seed;
    }

    public ProduktDetails getDetails() {
        return details;
    }

    public void setDetails(ProduktDetails details) {
        this.details = details;
    }
}
