/* <copyright>
 * Copyright (c) 2026, Janusch Rentenatus. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0 which
 * accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.musterrk.model.def;

import de.jare.jsoncasted.io.JsonItemDefinition;
import de.jare.jsoncasted.model.descriptor.JsonModelDescriptor;
import de.jare.jsoncasted.validation.core.ValidationResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Generator für das Musterprojekt: validiert die drei Modell-Definitionen (RkSeed, Tarif, Produkt), ruft
 * {@code describe()} auf und serialisiert die jeweilige Modell-Description per {@code saveAs} nach
 * {@code json/<bundle>/<main>_model.json} — dort lesen wjj und die Bundles sie wieder ein.
 *
 * <p>
 * Aufruf (Root = sandbox/musterrk): {@code mvn -q compile exec:java}</p>
 *
 * @author Janusch Rentenatus
 */
public class MusterRkGenerator {

    /**
     * Generates the model descriptions of all three musterrk bundles into {@code <root>/json/<bundle>/}.
     *
     * @param args unused; Root wählbar über System-Property {@code musterrk.root} (Default: Arbeitsverzeichnis).
     * @throws Exception if validation fails or a description cannot be written.
     */
    public static void main(String[] args) throws Exception {
        final Path root = Paths.get(System.getProperty("musterrk.root", ".")).toAbsolutePath().normalize();
        generate(root, RkSeedDefinition.getInstance(), "rkSeedBundle", "rk_seed");
        generate(root, TarifDefinition.getInstance(), "tarifBundle", "tarif");
        generate(root, ProduktDefinition.getInstance(), "produktBundle", "produkt");
        System.out.println("musterrk: all model descriptions generated below " + root.resolve("json"));
    }

    private static void generate(Path root, JsonItemDefinition definition, String bundle, String mainBase) throws Exception {
        final ValidationResult validation = definition.validateDefinition();
        System.out.println("=== validate " + definition.getModel().getmName() + " ===");
        System.out.println(validation.prettyPrint());
        if (validation.hasErrors()) {
            throw new IllegalStateException("Model " + definition.getModel().getmName() + " has validation errors");
        }
        final JsonModelDescriptor descriptor = definition.getModel().describe();
        final Path out = root.resolve("json").resolve(bundle).resolve(mainBase + "_model.json");
        Files.createDirectories(out.getParent());
        descriptor.saveAs(out.toString());
        System.out.println("written: " + out);
    }
}
