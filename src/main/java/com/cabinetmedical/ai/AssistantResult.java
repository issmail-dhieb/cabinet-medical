// src/main/java/com/cabinetmedical/ai/AssistantResult.java
package com.cabinetmedical.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Réponse de l'assistant, avec de quoi la vérifier : les résultats RÉELS des outils (ceux de la base,
 * pas du texte du modèle), l'heure de référence et le fuseau utilisés. Les objets JSON ne doivent pas
 * être modifiés par l'appelant.
 *
 * @param reponse   texte final du modèle
 * @param resultats un élément par outil réellement exécuté, dans l'ordre
 * @param maintenant date et heure de référence (dans le fuseau configuré)
 * @param fuseau    fuseau horaire utilisé pour toutes les dates
 * @param duree     durée totale de la demande
 */
public record AssistantResult(String reponse, List<ResultatOutil> resultats, LocalDateTime maintenant,
                              ZoneId fuseau, Duration duree) {

    /** Un outil exécuté : son nom, les arguments proposés par le modèle et le résultat complet du backend. */
    public record ResultatOutil(String outil, JsonObject arguments, JsonObject resultat) {

        /** Champ {@code status} du résultat (OK, NO_MATCH, AMBIGUOUS, TRUNCATED, INVALID_ARGUMENT, ERROR). */
        public String statut() {
            return texte(resultat, "status");
        }
    }

    /**
     * Intervalle de dates effectivement interrogé : {@code depuis} inclus, {@code avant} exclu, au format
     * {@code yyyy-MM-dd'T'HH:mm} ; null = sans limite. Pour {@code check_slot}, lire {@code date_heure}
     * dans le résultat de l'outil.
     */
    public record Plage(String depuis, String avant) {
    }

    public AssistantResult {
        resultats = List.copyOf(resultats);
    }

    /** Vrai si le modèle a répondu sans consulter la base (à signaler clairement dans l'interface). */
    public boolean aucuneRequete() {
        return resultats.isEmpty();
    }

    /** Les intervalles résolus par le backend ({@code range} des résultats), sans doublon, dans l'ordre. */
    public List<Plage> plages() {
        LinkedHashSet<Plage> plages = new LinkedHashSet<>();
        for (ResultatOutil outil : resultats) {
            JsonElement plage = outil.resultat().get("range");
            if (plage != null && plage.isJsonObject()) {
                JsonObject objet = plage.getAsJsonObject();
                String depuis = texte(objet, "from");
                String avant = texte(objet, "before");
                plages.add(new Plage(depuis.isEmpty() ? null : depuis, avant.isEmpty() ? null : avant));
            }
        }
        return List.copyOf(plages);
    }

    private static String texte(JsonObject objet, String champ) {
        JsonElement valeur = objet.get(champ);
        return valeur != null && valeur.isJsonPrimitive() ? valeur.getAsString() : "";
    }
}
