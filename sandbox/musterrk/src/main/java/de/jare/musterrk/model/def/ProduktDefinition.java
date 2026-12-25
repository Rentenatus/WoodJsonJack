/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model.def;

import de.jare.jsoncasted.io.JsonCastingLevel;
import de.jare.jsoncasted.io.JsonItemDefinition;
import de.jare.jsoncasted.model.JsonModel;
import de.jare.jsoncasted.model.item.JsonClass;
import de.jare.musterrk.model.Produkt;
import de.jare.musterrk.model.ProduktDetails;
import de.jare.musterrk.model.RkSeed;
import de.jare.musterrk.model.Tarif;

/**
 * Definition des Modells "Produkt" (Modell C im Szenario dependent-models.md): importiert zuerst RkSeed, dann
 * Tarif. Ergebnis: {@link Tarif} ist EXTERNAL, {@link RkSeed} ist EXTERNAL (direkter Import, kein Überklonen),
 * {@code TarifBaustein} kommt nur als DEEP_EXTERNAL mit und Felder darauf werden bei SURFACE_ONLY gekappt.
 *
 * @author Janusch Rentenatus
 */
public class ProduktDefinition implements JsonItemDefinition {

    /**
     * Singleton instance of ProduktDefinition.
     */
    public static final ProduktDefinition INSTANCE = new ProduktDefinition();

    /**
     * Returns the singleton instance.
     *
     * @return The singleton ProduktDefinition instance.
     */
    public static ProduktDefinition getInstance() {
        return INSTANCE;
    }

    private final JsonModel model;
    private final JsonClass produkt;

    /**
     * Constructs the Produkt model: imports RkSeed and Tarif publics, then adds the own types.
     */
    private ProduktDefinition() {
        model = new JsonModel("Produkt");
        model.addBasicModel();

        // Reihenfolge bewusst: erst Seed (RkSeed/TarifRechner landen als EXTERNAL), dann Tarif.
        model.importPublics(RkSeedDefinition.getInstance().getModel());
        model.importPublics(TarifDefinition.getInstance().getModel());

        final JsonClass asString = model.getJsonClass("String");
        final JsonClass asBoolean = model.getJsonClass("Boolean");
        // Lookup der importierten Klone: getJsonClass ist own-only, daher getDeepClass
        final JsonClass tarif = model.getDeepClass(Tarif.class); // EXTERNAL-Klon
        final JsonClass seed = model.getDeepClass(RkSeed.class); // EXTERNAL (direkter Import, kein Ueberklonen)

        final JsonClass details = model.newJsonReflect(ProduktDetails.class); // PROTECTED (Default)
        details.addField("beschreibung", asString);
        details.addField("aktiv", asBoolean);

        produkt = model.newJsonReflect(Produkt.class).asPublic();
        produkt.addField("produktName", asString);
        // Produktart: frei modellierter Enum aus RkSeed (EXTERNAL, per getDeepClass(String))
        produkt.addField("produktArt", model.getDeepClass("de.jare.musterrk.model.ProduktArt"));
        produkt.addField("tarif", tarif);
        produkt.addField("seed", seed);
        produkt.addField("details", details);

        // generator binding: classes -> the "pojo" set of rkSeedBundle's gen partition (imported)
        model.addGenerator("classes", "pojo");

        model.setRootNodeCast(produkt.getcName());
    }

    @Override
    public JsonModel getModel() {
        return model;
    }

    /**
     * Returns the root class of this model.
     *
     * @return the Produkt root JsonClass.
     */
    public JsonClass getProdukt() {
        return produkt;
    }

    @Override
    public JsonCastingLevel getCastingLevel() {
        return JsonCastingLevel.NECESSARY_CLASS_DEF;
    }
}
