// src/main/java/com/cabinetmedical/ai/Arguments.java
package com.cabinetmedical.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Set;

/** Lecture stricte des arguments proposés par le modèle : rien n'est accepté sans contrôle. */
final class Arguments {

    /** Argument refusé ; le message est renvoyé au modèle pour qu'il se corrige. */
    static final class Invalide extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Invalide(String message) {
            super(message);
        }
    }

    private static final int LONGUEUR_MAXIMALE = 80;

    private final JsonObject objet;

    Arguments(JsonObject objet, Set<String> autorises) {
        this.objet = objet == null ? new JsonObject() : objet;
        for (String cle : this.objet.keySet()) {
            if (!autorises.contains(cle)) {
                throw new Invalide("Argument inconnu : " + AssistantTools.nettoyer(cle));
            }
        }
    }

    /** Valeur de l'argument, ou null s'il est absent ou vide. */
    String texte(String nom) {
        JsonElement valeur = objet.get(nom);
        if (valeur == null || valeur.isJsonNull()) {
            return null;
        }
        if (!valeur.isJsonPrimitive() || valeur.getAsJsonPrimitive().isBoolean()) {
            throw new Invalide(nom + " doit être un texte.");
        }
        String texte = valeur.getAsString().strip();
        if (texte.length() > LONGUEUR_MAXIMALE) {
            throw new Invalide(nom + " est trop long.");
        }
        return texte.isEmpty() ? null : texte;
    }

    String obligatoire(String nom) {
        String valeur = texte(nom);
        if (valeur == null) {
            throw new Invalide(nom + " est obligatoire.");
        }
        return valeur;
    }

    /** Une des valeurs permises (sans tenir compte de la casse), ou la valeur par défaut. */
    String choix(String nom, String defaut, String... permises) {
        String valeur = texte(nom);
        if (valeur == null) {
            return defaut;
        }
        for (String permise : permises) {
            if (permise.equalsIgnoreCase(valeur)) {
                return permise;
            }
        }
        throw new Invalide(nom + " doit être l'une de ces valeurs : " + String.join(", ", permises));
    }

    Integer entier(String nom, int minimum, int maximum) {
        String valeur = texte(nom);
        if (valeur == null) {
            return null;
        }
        try {
            int nombre = Integer.parseInt(valeur);
            if (nombre >= minimum && nombre <= maximum) {
                return nombre;
            }
        } catch (NumberFormatException e) {
            // Même message que pour une valeur hors limites.
        }
        throw new Invalide(nom + " doit être un entier entre " + minimum + " et " + maximum + ".");
    }
}
