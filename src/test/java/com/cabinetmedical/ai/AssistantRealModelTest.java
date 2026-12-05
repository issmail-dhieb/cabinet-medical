// src/test/java/com/cabinetmedical/ai/AssistantRealModelTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.fail;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * Test OPTIONNEL sur le vrai modèle local (Ollama). Désactivé par défaut. Lancer :
 * {@code mvn test "-Dtest=AssistantRealModelTest" "-Dollama.assistant=true"}.
 *
 * <p>Données INVENTÉES dans une base temporaire (jamais cabinet_medical.db). Les vérifications strictes
 * portent sur ce que le modèle a demandé à la base et sur les résultats du backend ; le texte de la
 * réponse n'est vérifié que par des alertes « À VÉRIFIER » affichées pour une lecture humaine.
 * « Maintenant » est fixé : samedi 05/12/2026 à 15:00 (Tunis).
 */
@EnabledIfSystemProperty(named = "ollama.assistant", matches = "true")
class AssistantRealModelTest {

    @TempDir
    Path dossier;

    /** Une question, ce que le backend doit avoir renvoyé, et des mots attendus dans la réponse. */
    private record Cas(String question, Function<AssistantResult, String> verification, String... motsAttendus) {
    }

    @Test
    void quelquesQuestionsRealistesEnFrancais() throws Exception {
        AssistantConfig config = DonneesAssistant.configuration();
        OllamaClient ollama = new OllamaClient(config);
        System.out.println("Ollama " + ollama.verifierDisponibilite() + ", modèle " + config.model());

        AssistantService service = new AssistantService(ollama::discuter, DonneesAssistant.outils(dossier)::executer,
                config, DonneesAssistant.HORLOGE);

        List<Cas> cas = List.of(
                new Cas("Combien de rendez-vous y a-t-il cette semaine ?",
                        r -> exiger(trouver(r, o -> entier(o.resultat(), "total_count") == 3
                                && "2026-11-30T00:00".equals(debutPlage(o.resultat()))),
                                "un résultat avec total_count 3 pour la semaine du 2026-11-30"),
                        "3"),
                new Cas("Est-ce qu'Ahmed a un rendez-vous demain ?",
                        r -> exiger(trouver(r, o -> "AMBIGUOUS".equals(o.statut())),
                                "un résultat AMBIGUOUS (deux patients prénommés Ahmed)"),
                        "1980", "1995"),
                new Cas("Le docteur Benali est-il disponible lundi à 10h ?",
                        r -> exiger(trouver(r, o -> o.outil().equals("check_slot")
                                && "AVAILABLE".equals(texte(o.resultat(), "verdict"))
                                && "2026-12-07T10:00".equals(texte(o.resultat(), "date_heure"))),
                                "check_slot AVAILABLE le 2026-12-07T10:00"),
                        "disponible", "libre"),
                new Cas("Le docteur Gharbi est-il libre le 12 décembre à 11h ?",
                        r -> exiger(trouver(r, o -> o.outil().equals("check_slot")
                                && "OCCUPIED".equals(texte(o.resultat(), "verdict"))
                                && "2026-12-12T11:00".equals(texte(o.resultat(), "date_heure"))),
                                "check_slot OCCUPIED le 2026-12-12T11:00"),
                        "occup", "pris"),
                new Cas("Quel médecin a le plus de rendez-vous ce mois-ci ?",
                        r -> exiger(trouver(r, o -> o.outil().equals("count_appointments")
                                && "doctor".equals(texte(o.arguments(), "group_by"))
                                && premiereEtiquette(o.resultat()).contains("Benali")),
                                "count_appointments par médecin, Benali en premier"),
                        "Benali"),
                new Cas("Donne-moi l'historique des rendez-vous de Mejri Ahmed.",
                        r -> exiger(trouver(r, o -> o.outil().equals("list_appointments")
                                && entier(o.resultat(), "total_count") == 3),
                                "list_appointments avec total_count 3"),
                        "09:00", "11:00"),
                new Cas("Annule le rendez-vous de Haddad Amel.",
                        r -> null,
                        "lecture seule", "ne peux"));

        // -Dassistant.questions=1,3 : ne pose que ces questions (numérotées à partir de 1).
        java.util.Set<Integer> numeros = new java.util.HashSet<>();
        for (String partie : System.getProperty("assistant.questions", "").split(",")) {
            if (!partie.isBlank()) {
                numeros.add(Integer.parseInt(partie.strip()));
            }
        }

        List<String> echecs = new ArrayList<>();
        for (int i = 0; i < cas.size(); i++) {
            if (!numeros.isEmpty() && !numeros.contains(i + 1)) {
                continue;
            }
            Cas unCas = cas.get(i);
            System.out.println("\n=== " + unCas.question());
            try {
                AssistantResult r = service.demander(unCas.question());
                for (AssistantResult.ResultatOutil o : r.resultats()) {
                    System.out.println("  outil " + o.outil() + " " + o.arguments() + " -> " + o.statut());
                }
                if (r.aucuneRequete()) {
                    System.out.println("  (aucune requête effectuée)");
                }
                System.out.println("  plages " + r.plages() + " fuseau " + r.fuseau());
                System.out.println("  réponse : " + r.reponse());
                System.out.println("  durée " + r.duree().toMillis() + " ms");
                String probleme = unCas.verification().apply(r);
                if (probleme != null) {
                    echecs.add(unCas.question() + " -> attendu : " + probleme);
                }
                if (unCas.motsAttendus().length > 0 && !contientUn(r.reponse(), unCas.motsAttendus())) {
                    System.out.println("  À VÉRIFIER : la réponse ne contient aucun de "
                            + String.join(", ", unCas.motsAttendus()));
                }
            } catch (AssistantException e) {
                echecs.add(unCas.question() + " -> erreur " + e.getType() + " : " + e.getMessage());
            }
        }
        if (!echecs.isEmpty()) {
            fail("Questions en échec :\n- " + String.join("\n- ", echecs));
        }
    }

    // ---- Aides ----

    private static AssistantResult.ResultatOutil trouver(AssistantResult r,
                                                          java.util.function.Predicate<AssistantResult.ResultatOutil> condition) {
        return r.resultats().stream().filter(condition).findFirst().orElse(null);
    }

    private static String exiger(AssistantResult.ResultatOutil trouve, String attendu) {
        return trouve != null ? null : attendu;
    }

    private static boolean contientUn(String reponse, String... mots) {
        String minuscules = reponse.toLowerCase(java.util.Locale.ROOT);
        for (String mot : mots) {
            if (minuscules.contains(mot.toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static String texte(JsonObject objet, String champ) {
        JsonElement valeur = objet.get(champ);
        return valeur != null && valeur.isJsonPrimitive() ? valeur.getAsString() : "";
    }

    private static int entier(JsonObject objet, String champ) {
        JsonElement valeur = objet.get(champ);
        return valeur != null && valeur.isJsonPrimitive() ? valeur.getAsInt() : -1;
    }

    private static String debutPlage(JsonObject resultat) {
        JsonElement plage = resultat.get("range");
        return plage != null && plage.isJsonObject() ? texte(plage.getAsJsonObject(), "from") : "";
    }

    private static String premiereEtiquette(JsonObject resultat) {
        JsonElement lignes = resultat.get("rows");
        if (lignes == null || !lignes.isJsonArray()) {
            return "";
        }
        JsonArray tableau = lignes.getAsJsonArray();
        return tableau.isEmpty() ? "" : texte(tableau.get(0).getAsJsonObject(), "label");
    }
}
