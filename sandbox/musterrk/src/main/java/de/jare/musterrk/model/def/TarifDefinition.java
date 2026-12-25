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
import de.jare.musterrk.math.calculator.TarifRechner;
import de.jare.musterrk.model.RkSeed;
import de.jare.musterrk.model.Tarif;
import de.jare.musterrk.model.TarifBaustein;

/**
 * Definition des Modells "Tarif" (Modell B im Szenario dependent-models.md): importiert die PUBLIC-Typen von
 * RkSeed per {@code importPublics} (Default {@code SURFACE_ONLY}) — im Tarif sind sie EXTERNAL-Klone
 * (visibility=PROTECTED, origin=EXTERNAL). Der eigene Root {@link Tarif} ist PUBLIC (exportierbar nach Produkt),
 * {@link TarifBaustein} bleibt PROTECTED.
 *
 * @author Janusch Rentenatus
 */
public class TarifDefinition implements JsonItemDefinition {

    /**
     * Singleton instance of TarifDefinition.
     */
    public static final TarifDefinition INSTANCE = new TarifDefinition();

    /**
     * Returns the singleton instance.
     *
     * @return The singleton TarifDefinition instance.
     */
    public static TarifDefinition getInstance() {
        return INSTANCE;
    }

    private final JsonModel model;
    private final JsonClass tarif;

    /**
     * Constructs the Tarif model: imports the RkSeed publics, then adds the own types.
     */
    private TarifDefinition() {
        model = new JsonModel("Tarif");
        model.addBasicModel();

        // RkSeed-PUBLICs als EXTERNAL-Klone übernehmen (SURFACE_ONLY ist Default)
        model.importPublics(RkSeedDefinition.getInstance().getModel());

        final JsonClass asString = model.getJsonClass("String");
        final JsonClass asDouble = model.getJsonClass("Double");
        // Lookup der importierten Klone: getJsonClass ist own-only, daher getDeepClass (EXTERNAL-Klone)
        final JsonClass rechner = model.getDeepClass(TarifRechner.class); // EXTERNAL-Klon
        final JsonClass seed = model.getDeepClass(RkSeed.class); // EXTERNAL-Klon

        final JsonClass baustein = model.newJsonReflect(TarifBaustein.class); // PROTECTED (Default)
        baustein.addField("kode", asString);
        baustein.addField("preis", asDouble);

        tarif = model.newJsonReflect(Tarif.class).asPublic();
        tarif.addField("tarifName", asString);
        // Tarifierungs-Tarifart: frei modellierter Enum aus RkSeed (EXTERNAL-Klon, per getDeepClass(String))
        tarif.addField("tarifArt", model.getDeepClass("de.jare.musterrk.model.TarifArt"));
        tarif.addField("baustein", baustein);
        tarif.addField("rechner", rechner);
        tarif.addField("seed", seed);

        // generator binding: classes -> the "pojo" set of rkSeedBundle's gen partition (imported)
        model.addGenerator("classes", "pojo");

        model.setRootNodeCast(tarif.getcName());
    }

    @Override
    public JsonModel getModel() {
        return model;
    }

    /**
     * Returns the root class of this model.
     *
     * @return the Tarif root JsonClass.
     */
    public JsonClass getTarif() {
        return tarif;
    }

    @Override
    public JsonCastingLevel getCastingLevel() {
        return JsonCastingLevel.NECESSARY_CLASS_DEF;
    }
}
