// src/test/java/com/cabinetmedical/view/AssistantPresentationTest.java
package com.cabinetmedical.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cabinetmedical.ai.AssistantResult;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Textes de l'écran Assistant : testés sans fenêtre JavaFX. */
class AssistantPresentationTest {

    private static JsonObject json(String texte) {
        return JsonParser.parseString(texte).getAsJsonObject();
    }

    private static JsonElement element(String texte) {
        return JsonParser.parseString(texte);
    }

    private static AssistantResult.ResultatOutil outil(String nom, String resultat) {
        return new AssistantResult.ResultatOutil(nom, new JsonObject(), json(resultat));
    }

    private static AssistantResult resultat(List<AssistantResult.ResultatOutil> outils) {
        return new AssistantResult("Réponse.", outils, LocalDateTime.of(2026, 12, 5, 15, 0),
                ZoneId.of("Africa/Tunis"), Duration.ofMillis(12300));
    }

    @Test
    void lesValeursSontAfficheesEnFrancais() {
        assertEquals("06/12/2026 09:30", AssistantPresentation.valeur("date_heure", element("\"2026-12-06T09:30\"")));
        assertEquals("Planifié", AssistantPresentation.valeur("statut", element("\"PLANIFIE\"")));
        assertEquals("Annulé", AssistantPresentation.valeur("occupying_status", element("\"ANNULE\"")));
        assertEquals("Libre", AssistantPresentation.valeur("state", element("\"FREE\"")));
        assertEquals("Occupé", AssistantPresentation.valeur("state", element("\"OCCUPIED\"")));
        assertEquals("Médecin", AssistantPresentation.valeur("type", element("\"medecin\"")));
        assertEquals("Oui", AssistantPresentation.valeur("cancelled_exists", element("true")));
        assertEquals("06/12/2026", AssistantPresentation.valeur("label", element("\"2026-12-06\"")));
        assertEquals("3", AssistantPresentation.valeur("count", element("3")));
    }

    @Test
    void uneValeurInconnueEstAfficheeTelleQuelleSansErreur() {
        assertEquals("XYZ", AssistantPresentation.valeur("statut", element("\"XYZ\"")));
        assertEquals("pas une date", AssistantPresentation.valeur("date_heure", element("\"pas une date\"")));
        assertEquals("Benali Sonia (M1)", AssistantPresentation.valeur("label", element("\"Benali Sonia (M1)\"")));
        assertEquals("", AssistantPresentation.valeur("nom", null));
    }

    @Test
    void lesColonnesConnuesViennentDAbordPuisLesAutres() {
        JsonArray lignes = element("[{\"zzz\":1,\"nom\":\"A\",\"date_heure\":\"x\"},{\"statut\":\"PLANIFIE\",\"nom\":\"B\"}]")
                .getAsJsonArray();
        assertEquals(List.of("date_heure", "statut", "nom", "zzz"), AssistantPresentation.cles(lignes));
    }

    @Test
    void lesEntetesInconnuesSontMisesEnMajuscules() {
        assertEquals("MON CHAMP", AssistantPresentation.enteteColonne("mon_champ"));
        assertEquals("DATE ET HEURE", AssistantPresentation.enteteColonne("date_heure"));
        assertTrue(AssistantPresentation.estCleStatut("statut"));
        assertFalse(AssistantPresentation.estCleStatut("nom"));
    }

    @Test
    void sansRequeteLAvisDitQueLaReponseNeVientPasDeLaBase() {
        List<String> avis = AssistantPresentation.avis(resultat(List.of()));
        assertTrue(avis.get(0).startsWith("Aucune consultation de la base de données"));
    }

    @Test
    void avecRequeteLAvisDonneLaSourceLeFuseauLaPeriodeEtLaDuree() {
        AssistantResult.ResultatOutil comptage = outil("count_appointments", "{\"status\":\"OK\",\"count\":0,"
                + "\"truncated\":false,\"rows\":[],\"total_count\":3,"
                + "\"range\":{\"from\":\"2026-11-30T00:00\",\"before\":\"2026-12-07T00:00\"}}");
        List<String> avis = AssistantPresentation.avis(resultat(List.of(comptage)));
        assertEquals("Réponse fondée sur la base de données actuelle, le 05/12/2026 15:00 (fuseau Africa/Tunis).",
                avis.get(0));
        assertEquals("Période interrogée : à partir du 30/11/2026 00:00, jusqu'au 07/12/2026 00:00 (exclu).",
                avis.get(1));
        assertEquals("Durée : 12,3 s.", avis.get(2));
    }

    @Test
    void leResumeDUnComptageDonneLeTotalEtLaRepartitionParStatut() {
        List<String> resume = AssistantPresentation.resume(outil("count_appointments",
                "{\"status\":\"OK\",\"count\":0,\"truncated\":false,\"rows\":[],\"total_count\":3,"
                        + "\"counts_by_status\":{\"EFFECTUE\":1,\"PLANIFIE\":2}}"));
        assertEquals(List.of("Total : 3 (Effectué 1, Planifié 2)."), resume);
    }

    @Test
    void leResumeDUneVerificationDeCreneauDonneLeVerdictEnFrancais() {
        List<String> resume = AssistantPresentation.resume(outil("check_slot",
                "{\"status\":\"OK\",\"count\":1,\"truncated\":false,\"rows\":[],\"verdict\":\"OCCUPIED\","
                        + "\"reasons\":[],\"date_heure\":\"2026-12-12T11:00\"}"));
        assertEquals(List.of("Créneau déjà pris : 12/12/2026 11:00."), resume);

        List<String> impossible = AssistantPresentation.resume(outil("check_slot",
                "{\"status\":\"OK\",\"count\":0,\"truncated\":false,\"rows\":[],\"verdict\":\"NOT_BOOKABLE\","
                        + "\"reasons\":[\"Ce créneau est dans le passé.\"],\"date_heure\":\"2026-12-01T10:00\"}"));
        assertEquals("Créneau non réservable : 01/12/2026 10:00. Ce créneau est dans le passé.", impossible.get(0));
    }

    @Test
    void uneListeIncompleteEstSignaleeAvecLeTotal() {
        List<String> resume = AssistantPresentation.resume(outil("list_appointments",
                "{\"status\":\"TRUNCATED\",\"count\":50,\"truncated\":true,\"rows\":[],\"total_count\":120}"));
        assertTrue(resume.contains("Liste incomplète : 50 lignes affichées sur 120."));
    }

    @Test
    void sansResultatLeResumeLeDitEtNAfficheAucunTotal() {
        List<String> resume = AssistantPresentation.resume(outil("find_patients",
                "{\"status\":\"NO_MATCH\",\"count\":0,\"truncated\":false,\"rows\":[],\"total_count\":0}"));
        assertEquals(List.of("Aucun résultat pour ces critères."), resume);
    }
}
