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
import de.jare.jsoncasted.lang.JsonNodeType;
import de.jare.jsoncasted.model.JsonEnumTemplate;
import de.jare.jsoncasted.model.JsonModel;
import de.jare.jsoncasted.model.builder.JsonReflectBuilder;
import de.jare.jsoncasted.model.item.JsonClass;
import de.jare.musterrk.math.calculator.TarifRechner;
import de.jare.musterrk.model.Bearbeitung;
import de.jare.musterrk.model.Berechnung;
import de.jare.musterrk.model.RkSeed;

/**
 * Definition des Modells "RkSeed" (Modell A im Szenario dependent-models.md): fast nur PUBLIC-Deklarationen —
 * Default ist PROTECTED, daher explizit {@code asPublic()} pro exportierbarem Typ.
 *
 * @author Janusch Rentenatus
 */
public class RkSeedDefinition implements JsonItemDefinition {

    /**
     * Singleton instance of RkSeedDefinition.
     */
    public static final RkSeedDefinition INSTANCE = new RkSeedDefinition();

    /**
     * Returns the singleton instance.
     *
     * @return The singleton RkSeedDefinition instance.
     */
    public static RkSeedDefinition getInstance() {
        return INSTANCE;
    }

    private final JsonModel model;
    private final JsonClass rkSeed;

    /**
     * Constructs the RkSeed model: root {@link RkSeed} (PUBLIC) plus the mock calculator {@link TarifRechner}
     * (PUBLIC), so both are exportable/referenzierbar for importing models.
     */
    private RkSeedDefinition() {
        model = new JsonModel("RkSeed");
        model.addBasicModel();

        final JsonClass asString = model.getJsonClass("String");
        final JsonClass asDouble = model.getJsonClass("Double");

        // M1a strategy: NOT registered as a plain class (that would route it into classesRepo) —
        // constructed directly and registered via addStrategy, so describe() marks it strategy=true
        // and the C5 write transform puts it into strategiesRepo (generated with mode=MERGE)
        final JsonClass rechner = new JsonClass(TarifRechner.class.getTypeName(), JsonNodeType.OBJECT,
                new JsonReflectBuilder(TarifRechner.class));
        rechner.asPublic();
        rechner.addField("basisPreis", asDouble);
        rechner.addField("faktor", asDouble);
        rechner.addField("steuerSatz", asDouble);
        rechner.addField("ergebnis", asDouble);

        // Frei modellierte Enums (ohne Java-Enumklasse): PUBLIC, landen als permittedValues im Descriptor
        final JsonClass tarifArt = freierEnum("de.jare.musterrk.model.TarifArt",
                new String[][]{{"PRIVAT", "privat"}, {"GEWERBE", "gewerbe"}, {"EXPORT", "export"}});
        freierEnum("de.jare.musterrk.model.ProduktArt",
                new String[][]{{"PAKET", "paket"}, {"MODUL", "modul"}, {"LIZENZ", "lizenz"}});
        freierEnum("de.jare.musterrk.model.GewinnVerband",
                new String[][]{{"POSITIV", "positiv"}, {"NEGATIV", "negativ"}, {"AUSGEGLICHEN", "ausgeglichen"}});
        freierEnum("de.jare.musterrk.model.TarifierungsArt",
                new String[][]{{"PAUSCHAL", "pauschal"}, {"PROZENTUAL", "prozentual"}, {"NACH_LEISTUNG", "nach_leistung"}});
        freierEnum("de.jare.musterrk.model.TarifierungsZweck",
                new String[][]{{"GRUNDPRAEMIE", "grundpraemie"}, {"ZUSCHLAG", "zuschlag"}, {"RABATT", "rabatt"}});
        final JsonClass bearbeitungsZweck = freierEnum("de.jare.musterrk.model.BearbeitungsZweck",
                new String[][]{{"ERFASSEN", "erfassen"}, {"PRUEFEN", "pruefen"}, {"BERECHNEN", "berechnen"}, {"SPEICHERN", "speichern"}});

        // Bearbeitung (PUBLIC) mit Bearbeitungszweck + Berechnung; Berechnung (PUBLIC) mit Zweck.
        // Die Berechnungen werden später durch die Mathe-Kalkulatoren (math.calculator) durchgereicht.
        final JsonClass berechnung = model.newJsonReflect(Berechnung.class).asPublic();
        berechnung.addField("zweck", bearbeitungsZweck);

        final JsonClass bearbeitung = model.newJsonReflect(Bearbeitung.class).asPublic();
        bearbeitung.addField("bearbeitungsZweck", bearbeitungsZweck);
        bearbeitung.addField("berechnung", berechnung);

        rkSeed = model.newJsonReflect(RkSeed.class).asPublic();
        rkSeed.addField("seedName", asString);
        rkSeed.addField("seedVersion", asString);
        rkSeed.addField("tarifArt", tarifArt);
        rkSeed.addField("rechner", rechner);
        rkSeed.addField("bearbeitung", bearbeitung);

        // TarifRechner is the M1a strategy of this model: user-editable calc logic, generated with
        // mode=MERGE (strategiesRepo) - the demo for the merge level (generation-levels.md)
        model.addStrategy(rechner);

        // generator binding (generation-levels.md §2): level repo -> GeneratorSet name key, resolved
        // in the gen partition of rkSeedBundle (imported by tarif/produkt bundles)
        model.addGenerator("classes", "pojo");
        model.addGenerator("enums", "enum");
        model.addGenerator("strategies", "strategy");

        model.setRootNodeCast(rkSeed.getcName());
    }

    /**
     * Erzeugt einen frei modellierten Enum-Typ (nodeType STRING, FreierEnumBuilder) mit den gegebenen
     * name/literal-Paaren, PUBLIC, und registriert ihn im Modell.
     *
     * @param cName der vollqualifizierte Typname im Modell.
     * @param nameLiteralPaare Paare {name, literal} — literal ist der String im JSON.
     * @return die registrierte Enum-JsonClass.
     */
    private JsonClass freierEnum(String cName, String[][] nameLiteralPaare) {
        final JsonEnumTemplate[] values = new JsonEnumTemplate[nameLiteralPaare.length];
        for (int i = 0; i < nameLiteralPaare.length; i++) {
            values[i] = new FreierEnumWert(nameLiteralPaare[i][0], nameLiteralPaare[i][1]);
        }
        final JsonClass enumClass = new JsonClass(cName, JsonNodeType.STRING, new FreierEnumBuilder());
        enumClass.setValuesArray(values);
        enumClass.asPublic();
        model.addClass(enumClass);
        return enumClass;
    }

    @Override
    public JsonModel getModel() {
        return model;
    }

    /**
     * Returns the root class of this model.
     *
     * @return the RkSeed root JsonClass.
     */
    public JsonClass getRkSeed() {
        return rkSeed;
    }

    @Override
    public JsonCastingLevel getCastingLevel() {
        return JsonCastingLevel.NECESSARY_CLASS_DEF;
    }
}
