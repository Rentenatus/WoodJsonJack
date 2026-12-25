package de.jare.musterrk.math.calculator;

/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
/**
 * Gemockte Mathematik als Muster: Parameter rein (Basispreis, Faktor, Steuersatz), Ergebnis raus. Wird in den
 * Modellen RkSeed/Tarif als JsonClass geführt, damit Berechnungen als typisierte, verlinkbare Objekte im JSON
 * erscheinen.
 *
 * @author Janusch Rentenatus
 */
public class TarifRechner {
    private double basisPreis;
    private double faktor;
    private double steuerSatz;
    private double ergebnis;
    public TarifRechner() {
    }
    /**
     * Führt die Mock-Berechnung aus: {@code ergebnis = basisPreis * faktor * (1 + steuerSatz)}.
     *
     * @return das berechnete Ergebnis.
     */
    public double calc() {
        ergebnis = basisPreis * faktor * (1.0 + steuerSatz);
        return ergebnis;
    }
    public double getBasisPreis() {
        return basisPreis;
    }
    public void setBasisPreis(double basisPreis) {
        this.basisPreis = basisPreis;
    }
    public double getFaktor() {
        return faktor;
    }
    public void setFaktor(double faktor) {
        this.faktor = faktor;
    }
    public double getSteuerSatz() {
        return steuerSatz;
    }
    public void setSteuerSatz(double steuerSatz) {
        this.steuerSatz = steuerSatz;
    }
    public double getErgebnis() {
        return ergebnis;
    }
    public void setErgebnis(double ergebnis) {
        this.ergebnis = ergebnis;
    }
    public void setBasisPreis(Double basisPreis) { this.basisPreis = basisPreis; }
    public void setFaktor(Double faktor) { this.faktor = faktor; }
    public void setSteuerSatz(Double steuerSatz) { this.steuerSatz = steuerSatz; }
    public void setErgebnis(Double ergebnis) { this.ergebnis = ergebnis; }
}

