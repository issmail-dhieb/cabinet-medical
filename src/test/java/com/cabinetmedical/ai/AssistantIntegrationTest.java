// src/test/java/com/cabinetmedical/ai/AssistantIntegrationTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Le service avec les VRAIS outils sur une base temporaire de données inventées, et un faux
 * modèle scripté. « Maintenant » : samedi 05/12/2026 à 15:00 (Tunis).
 */
class AssistantIntegrationTest {

    @TempDir
    Path dossier;

    private AssistantTools outils;
    private ModeleScripte modele;
    private AssistantService service;

    @BeforeEach
    void preparer() throws SQLException {
        outils = DonneesAssistant.outils(dossier);
        modele = new ModeleScripte();
        service = new AssistantService(modele, outils::executer, DonneesAssistant.configuration(),
                DonneesAssistant.HORLOGE);
    }

    @Test
    void uneVerificationDeCreneauInterrogeVraimentLaBase() throws Exception {
        modele.appelle("check_slot", ModeleScripte.arguments("doctor", "Benali", "date", "2026-12-07", "time", "10:00"))
                .repond("Le Dr Benali est libre lundi 07/12/2026 à 10:00.");

        AssistantResult resultat = service.demander("Le docteur Benali est-il disponible lundi à 10h ?");

        JsonObject creneau = resultat.resultats().get(0).resultat();
        assertEquals("AVAILABLE", creneau.get("verdict").getAsString());
        assertEquals("2026-12-07T10:00", creneau.get("date_heure").getAsString());
        assertTrue(dernierMessageDuAppel(1).contains("AVAILABLE"));
    }

    @Test
    void unCreneauPrisEstSignaleOccupe() throws Exception {
        modele.appelle("check_slot", ModeleScripte.arguments("doctor", "M2", "date", "2026-12-12", "time", "11:00"))
                .repond("Ce créneau est déjà pris.");
        AssistantResult resultat = service.demander("Gharbi est libre le 12 décembre à 11h ?");
        assertEquals("OCCUPIED", resultat.resultats().get(0).resultat().get("verdict").getAsString());
    }

    @Test
    void unNomPartageDonneAmbiguSansDonneesCompletesPourLeModele() throws Exception {
        modele.appelle("list_appointments", ModeleScripte.arguments("patient_name", "ahmed", "period", "tomorrow"))
                .repond("Plusieurs patients s'appellent Ahmed : précisez l'année de naissance.");

        AssistantResult resultat = service.demander("Ahmed a-t-il un rendez-vous demain ?");

        assertEquals("AMBIGUOUS", resultat.resultats().get(0).statut());
        String vuParLeModele = dernierMessageDuAppel(1);
        assertFalse(vuParLeModele.contains("20111111"));
        assertFalse(vuParLeModele.contains("1980-03-01"));
        assertTrue(vuParLeModele.contains("1980"));
    }

    @Test
    void leComptageParMedecinRenvoieLaPlageEtLeFuseau() throws Exception {
        modele.appelle("count_appointments", ModeleScripte.arguments("group_by", "doctor", "period", "this_month"))
                .repond("Le Dr Benali a le plus de rendez-vous.");

        AssistantResult resultat = service.demander("Quel médecin a le plus de rendez-vous ce mois-ci ?");

        JsonObject premier = resultat.resultats().get(0).resultat().getAsJsonArray("rows")
                .get(0).getAsJsonObject();
        assertTrue(premier.get("label").getAsString().contains("Benali"));
        assertEquals(4, premier.get("count").getAsInt());
        assertEquals(List.of(new AssistantResult.Plage("2026-12-01T00:00", "2027-01-01T00:00")),
                resultat.plages());
        assertEquals("Africa/Tunis", resultat.fuseau().getId());
    }

    @Test
    void leComptageSansGroupeDonneLeTotalEtLeDetailParStatut() throws Exception {
        modele.appelle("count_appointments", ModeleScripte.arguments("period", "this_week"))
                .repond("Il y a des rendez-vous cette semaine.");

        AssistantResult resultat = service.demander("Combien de rendez-vous cette semaine ?");

        JsonObject json = resultat.resultats().get(0).resultat();
        assertEquals(3, json.get("total_count").getAsInt());
        int somme = 0;
        for (var entree : json.getAsJsonObject("counts_by_status").entrySet()) {
            somme += entree.getValue().getAsInt();
        }
        assertEquals(3, somme);
    }

    @Test
    void uneErreurDArgumentRevientAuModelePourQuIlSeCorrige() throws Exception {
        modele.appelle("check_slot", ModeleScripte.arguments("doctor", "Benali", "date", "demain", "time", "10:00"))
                .appelle("check_slot", ModeleScripte.arguments("doctor", "Benali", "date", "2026-12-06", "time", "10:00"))
                .repond("Le Dr Benali est libre demain à 10:00.");

        AssistantResult resultat = service.demander("Benali libre demain à 10h ?");

        assertEquals("INVALID_ARGUMENT", resultat.resultats().get(0).statut());
        assertEquals("OK", resultat.resultats().get(1).statut());
        assertEquals("AVAILABLE", resultat.resultats().get(1).resultat().get("verdict").getAsString());
    }

    /** Les arguments déclarés dans les définitions sont tous acceptés par les outils (pas de « Argument inconnu »). */
    @Test
    void chaqueArgumentDeclarePourLeModeleEstAccepteParLOutil() {
        for (JsonElement element : AssistantTools.definitions()) {
            JsonObject fonction = element.getAsJsonObject().getAsJsonObject("function");
            String nom = fonction.get("name").getAsString();
            JsonObject proprietes = fonction.getAsJsonObject("parameters").getAsJsonObject("properties");
            for (String propriete : proprietes.keySet()) {
                JsonObject definition = proprietes.getAsJsonObject(propriete);
                JsonObject arguments = new JsonObject();
                if (definition.has("enum")) {
                    arguments.addProperty(propriete, definition.getAsJsonArray("enum").get(0).getAsString());
                } else if (definition.get("type").getAsString().equals("integer")) {
                    arguments.addProperty(propriete, 1990);
                } else {
                    arguments.addProperty(propriete, "ab");
                }
                JsonObject resultat = outils.executer(nom, arguments);
                String note = resultat.has("note") ? resultat.get("note").getAsString() : "";
                assertFalse(note.startsWith("Argument inconnu"), nom + " refuse l'argument " + propriete);
            }
        }
    }

    /** Contenu du dernier message envoyé au modèle lors de son n-ième appel (0 = premier). */
    private String dernierMessageDuAppel(int appel) {
        List<ChatMessage> messages = modele.appels.get(appel);
        return messages.get(messages.size() - 1).content();
    }
}
