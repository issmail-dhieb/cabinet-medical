// src/main/java/com/cabinetmedical/ai/AssistantGuard.java
package com.cabinetmedical.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Dernier filet de sécurité sur le texte du modèle : si la réponse affirme qu'il n'y a « aucun rendez-vous »
 * alors que le résultat réel de la base indique un total supérieur à 0, le texte du modèle est remplacé par
 * une phrase construite à partir du chiffre de la base. Le détail des données reste affiché à côté.
 * Les autres réponses ne sont modifiées que pour retirer le gras Markdown (** et __),
 * que l'interface n'affiche pas.
 */
final class AssistantGuard {

    /** « aucun rendez-vous », « pas de rdv », « 0 rendez-vous »... sauf « aucun rendez-vous annulé ». */
    private static final Pattern AUCUN = Pattern.compile(
            "\\b(aucun|aucune|pas de|zero|0)\\s+(rendez-vous|rdv)\\b(?!\\s+annul)");

    private AssistantGuard() {
    }

    static String corriger(String reponse, List<AssistantResult.ResultatOutil> resultats) {
        return corrigerContradiction(nettoyerMarkdown(reponse), resultats);
    }

    /** Retire le gras Markdown (** et __) : l'interface affiche du texte brut. */
    static String nettoyerMarkdown(String texte) {
        return texte == null ? null : texte.replace("**", "").replace("__", "");
    }

    private static String corrigerContradiction(String reponse,
            List<AssistantResult.ResultatOutil> resultats) {
        if (reponse == null || reponse.isBlank() || resultats == null || resultats.isEmpty()) {
            return reponse;
        }
        if (!AUCUN.matcher(normaliser(reponse)).find()) {
            return reponse;
        }
        long total = dernierTotal(resultats);
        if (total <= 0) {
            return reponse;
        }
        return "La base contient " + total + " rendez-vous"
                + " pour cette recherche (voir le détail ci-dessous).";
    }

    /** Total du dernier outil exécuté qui en donne un (-1 si aucun). */
    private static long dernierTotal(List<AssistantResult.ResultatOutil> resultats) {
        for (int i = resultats.size() - 1; i >= 0; i--) {
            JsonObject r = resultats.get(i).resultat();
            JsonElement valeur = r == null ? null : r.get("total_count");
            if (valeur != null && valeur.isJsonPrimitive() && valeur.getAsJsonPrimitive().isNumber()) {
                return valeur.getAsLong();
            }
        }
        return -1;
    }

    private static String normaliser(String texte) {
        String sansAccents = Normalizer.normalize(texte, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return sansAccents.replace('\u2019', '\'').toLowerCase(Locale.ROOT);
    }
}
