// src/main/java/com/cabinetmedical/view/AssistantPresentation.java
package com.cabinetmedical.view;

import com.cabinetmedical.ai.AssistantResult;
import com.cabinetmedical.model.StatutRendezVous;
import com.cabinetmedical.util.FormatUtil;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Textes et colonnes affichés par l'écran de l'assistant, à partir des résultats RÉELS des outils.
 * Cette classe ne dépend pas de JavaFX : elle se teste sans fenêtre.
 */
public final class AssistantPresentation {

    private static final DateTimeFormatter FORMAT_ISO_DATE_HEURE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    /** Ordre d'affichage des colonnes connues ; les autres suivent dans l'ordre d'apparition. */
    private static final List<String> ORDRE = List.of("date_heure", "patient", "medecin", "medecin_matricule",
            "statut", "type", "nom", "prenom", "annee_naissance", "telephone_fin", "matricule", "specialite",
            "state", "occupying_status", "cancelled_exists", "label", "count");

    private static final Map<String, String> ENTETES = Map.ofEntries(
            Map.entry("date_heure", "DATE ET HEURE"),
            Map.entry("patient", "PATIENT"),
            Map.entry("medecin", "MÉDECIN"),
            Map.entry("medecin_matricule", "MATRICULE"),
            Map.entry("matricule", "MATRICULE"),
            Map.entry("statut", "STATUT"),
            Map.entry("type", "TYPE"),
            Map.entry("nom", "NOM"),
            Map.entry("prenom", "PRÉNOM"),
            Map.entry("annee_naissance", "NAISSANCE (ANNÉE)"),
            Map.entry("telephone_fin", "TÉLÉPHONE (4 DERNIERS CHIFFRES)"),
            Map.entry("specialite", "SPÉCIALITÉ"),
            Map.entry("state", "ÉTAT"),
            Map.entry("occupying_status", "STATUT DU RENDEZ-VOUS"),
            Map.entry("cancelled_exists", "RENDEZ-VOUS ANNULÉ"),
            Map.entry("label", "GROUPE"),
            Map.entry("count", "NOMBRE"));

    private static final Map<String, String> TITRES_OUTILS = Map.of(
            "find_patients", "Patients trouvés",
            "find_doctors", "Médecins trouvés",
            "list_appointments", "Rendez-vous trouvés",
            "check_slot", "Vérification du créneau",
            "count_appointments", "Comptage des rendez-vous");

    private AssistantPresentation() {
    }

    // ---------- Colonnes et valeurs ----------

    public static String titreOutil(String outil) {
        return TITRES_OUTILS.getOrDefault(outil, outil);
    }

    public static String enteteColonne(String cle) {
        return ENTETES.getOrDefault(cle, cle.toUpperCase(Locale.ROOT).replace('_', ' '));
    }

    /** Clés des colonnes d'un tableau de lignes : celles qu'on connaît d'abord, puis les autres. */
    public static List<String> cles(JsonArray lignes) {
        Set<String> presentes = new LinkedHashSet<>();
        for (JsonElement ligne : lignes) {
            if (ligne.isJsonObject()) {
                presentes.addAll(ligne.getAsJsonObject().keySet());
            }
        }
        List<String> resultat = new ArrayList<>();
        for (String connue : ORDRE) {
            if (presentes.remove(connue)) {
                resultat.add(connue);
            }
        }
        resultat.addAll(presentes);
        return resultat;
    }

    /** Vrai si la colonne contient un statut de rendez-vous (affiché avec un badge). */
    public static boolean estCleStatut(String cle) {
        return cle.equals("statut") || cle.equals("occupying_status");
    }

    /** Texte affiché pour une valeur : dates au format français, statuts en français, oui/non. */
    public static String valeur(String cle, JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (!element.isJsonPrimitive()) {
            return element.toString();
        }
        if (element.getAsJsonPrimitive().isBoolean()) {
            return element.getAsBoolean() ? "Oui" : "Non";
        }
        String texte = element.getAsString();
        return switch (cle) {
            case "statut", "occupying_status" -> libelleStatut(texte);
            case "date_heure" -> dateHeure(texte);
            case "state" -> texte.equals("FREE") ? "Libre" : texte.equals("OCCUPIED") ? "Occupé" : texte;
            case "type" -> texte.equals("medecin") ? "Médecin" : texte.equals("patient") ? "Patient" : texte;
            case "label" -> jour(texte);
            default -> texte;
        };
    }

    public static String libelleStatut(String code) {
        try {
            return StatutRendezVous.depuisCode(code).getLibelle();
        } catch (IllegalArgumentException e) {
            return code;
        }
    }

    private static String dateHeure(String texte) {
        try {
            return FormatUtil.formaterDateHeure(LocalDateTime.parse(texte, FORMAT_ISO_DATE_HEURE));
        } catch (DateTimeParseException e) {
            return texte;
        }
    }

    private static String jour(String texte) {
        try {
            return FormatUtil.formaterDate(LocalDate.parse(texte));
        } catch (DateTimeParseException e) {
            return texte;
        }
    }

    // ---------- Avis sous la réponse ----------

    /** Ce que l'utilisateur doit savoir pour juger la réponse : source, période, fuseau, durée. */
    public static List<String> avis(AssistantResult resultat) {
        List<String> lignes = new ArrayList<>();
        if (resultat.aucuneRequete()) {
            lignes.add("Aucune consultation de la base de données : cette réponse ne s'appuie sur aucune donnée "
                    + "du cabinet.");
        } else {
            lignes.add("Réponse fondée sur la base de données actuelle, le "
                    + FormatUtil.formaterDateHeure(resultat.maintenant())
                    + " (fuseau " + resultat.fuseau().getId() + ").");
        }
        for (AssistantResult.Plage plage : resultat.plages()) {
            lignes.add(descriptionPlage(plage));
        }
        lignes.add(String.format(Locale.FRENCH, "Durée : %.1f s.", resultat.duree().toMillis() / 1000.0));
        return lignes;
    }

    public static String descriptionPlage(AssistantResult.Plage plage) {
        String debut = plage.depuis() == null ? "sans limite de début" : "à partir du " + dateHeure(plage.depuis());
        String fin = plage.avant() == null ? "sans limite de fin" : "jusqu'au " + dateHeure(plage.avant())
                + " (exclu)";
        return "Période interrogée : " + debut + ", " + fin + ".";
    }

    // ---------- Résumé d'un résultat d'outil ----------

    /** Lignes de texte résumant un résultat d'outil, au-dessus de son tableau. */
    public static List<String> resume(AssistantResult.ResultatOutil outil) {
        JsonObject r = outil.resultat();
        List<String> lignes = new ArrayList<>();
        switch (outil.statut()) {
            case "NO_MATCH" -> lignes.add("Aucun résultat pour ces critères.");
            case "AMBIGUOUS" -> lignes.add("Plusieurs personnes correspondent : une précision est nécessaire.");
            case "INVALID_ARGUMENT" -> lignes.add("Appel refusé par l'application. " + texte(r, "note"));
            case "ERROR" -> lignes.add("La base de données n'a pas pu être lue.");
            default -> {
            }
        }
        if (r.has("verdict")) {
            lignes.add(verdict(r));
        }
        if (r.has("total_count") && !outil.statut().equals("NO_MATCH")) {
            lignes.add(total(r));
        }
        if (r.has("truncated") && r.get("truncated").isJsonPrimitive() && r.get("truncated").getAsBoolean()) {
            String sur = r.has("total_count") ? " sur " + texte(r, "total_count") : "";
            lignes.add("Liste incomplète : " + texte(r, "count") + " lignes affichées" + sur + ".");
        }
        return lignes;
    }

    private static String total(JsonObject r) {
        StringBuilder total = new StringBuilder("Total : ").append(texte(r, "total_count"));
        JsonElement parStatut = r.get("counts_by_status");
        if (parStatut != null && parStatut.isJsonObject() && !parStatut.getAsJsonObject().isEmpty()) {
            List<String> parties = new ArrayList<>();
            for (Map.Entry<String, JsonElement> entree : parStatut.getAsJsonObject().entrySet()) {
                parties.add(libelleStatut(entree.getKey()) + " " + entree.getValue().getAsString());
            }
            total.append(" (").append(String.join(", ", parties)).append(")");
        }
        return total.append('.').toString();
    }

    private static String verdict(JsonObject r) {
        String verdict = texte(r, "verdict");
        String creneau = dateHeure(texte(r, "date_heure"));
        return switch (verdict) {
            case "AVAILABLE" -> "Créneau disponible : " + creneau + ".";
            case "OCCUPIED" -> "Créneau déjà pris : " + creneau + ".";
            case "NOT_BOOKABLE" -> "Créneau non réservable : " + creneau + ". " + raisons(r);
            default -> verdict;
        };
    }

    private static String raisons(JsonObject r) {
        JsonElement raisons = r.get("reasons");
        if (raisons == null || !raisons.isJsonArray()) {
            return "";
        }
        List<String> textes = new ArrayList<>();
        raisons.getAsJsonArray().forEach(raison -> textes.add(raison.getAsString()));
        return String.join(" ", textes);
    }

    private static String texte(JsonObject objet, String champ) {
        JsonElement valeur = objet.get(champ);
        return valeur != null && valeur.isJsonPrimitive() ? valeur.getAsString() : "";
    }
}
