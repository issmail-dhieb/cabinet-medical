// src/test/java/com/cabinetmedical/ai/AssistantToolsTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cabinetmedical.BaseTemporaire;
import com.cabinetmedical.database.DatabaseConnection;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Données inventées. « Maintenant » : samedi 05/12/2026 à 15:00 (Tunis). */
class AssistantToolsTest {

    @TempDir
    Path dossier;

    private AssistantTools outils;

    @BeforeEach
    void preparer() throws SQLException {
        DatabaseConnection connexion = BaseTemporaire.creerBaseTemporaire(dossier);
        try (Connection connection = connexion.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO medecins VALUES ('M1','Benali','Sonia','Cardiologie','71000001')");
            statement.execute("INSERT INTO medecins VALUES ('M2','Gharbi','Karim','Pédiatrie','71000002')");
            statement.execute("INSERT INTO patients VALUES ('20111111','Mejri','Ahmed','1980-03-01')");
            statement.execute("INSERT INTO patients VALUES ('20222222','Saidi','Ahmed','1995-07-09')");
            statement.execute("INSERT INTO patients VALUES ('20333333','Haddad','Amel','2001-01-20')");
        }
        rendezVous(connexion, "M1", "20111111", "2026-12-03T09:00", "EFFECTUE");
        rendezVous(connexion, "M1", "20111111", "2026-12-06T00:00", "PLANIFIE");
        rendezVous(connexion, "M1", "20222222", "2026-12-06T23:45", "PLANIFIE");
        rendezVous(connexion, "M1", "20333333", "2026-12-07T00:00", "PLANIFIE");
        rendezVous(connexion, "M2", "20333333", "2026-12-12T10:00", "ANNULE");
        rendezVous(connexion, "M2", "20111111", "2026-12-12T11:00", "PLANIFIE");
        outils = new AssistantTools(
                new ReadOnlyDatabase(dossier.resolve("test_cabinet.db"), java.time.Duration.ofSeconds(5)),
                AssistantConfig.depuis(new Properties()),
                Clock.fixed(Instant.parse("2026-12-05T14:00:00Z"), ZoneOffset.UTC));
    }

    private static void rendezVous(DatabaseConnection connexion, String medecin, String patient,
                                   String quand, String statut) throws SQLException {
        BaseTemporaire.insererRendezVousPatient(connexion, medecin, patient, quand, statut);
    }

    private JsonObject appeler(String outil, String arguments) {
        return outils.executer(outil, JsonParser.parseString(arguments.replace('\'', '"')).getAsJsonObject());
    }

    private static String statut(JsonObject r) {
        return r.get("status").getAsString();
    }

    private static int total(JsonObject r) {
        return r.get("total_count").getAsInt();
    }

    @Test
    void unNomPartageEstSignaleAmbiguSansDonneesCompletes() {
        JsonObject r = appeler("list_appointments", "{'patient_name':'ahmed'}");
        assertEquals("AMBIGUOUS", statut(r));
        assertEquals(2, r.get("count").getAsInt());
        assertFalse(r.toString().contains("20111111"));
        assertFalse(r.toString().contains("1980-03-01"));
        assertEquals("OK", statut(appeler("list_appointments",
                "{'patient_name':'ahmed','phone_last4':'1111','status':'ALL'}")));
        assertEquals(1, appeler("find_patients", "{'name':'ahmed','birth_year':1995}").get("count").getAsInt());
    }

    @Test
    void lesBornesDeJourEtDeSemaineSontExactes() {
        assertEquals(2, total(appeler("list_appointments", "{'period':'tomorrow'}")));
        // Semaine du lundi 30/11 au dimanche 06/12 ; la suivante commence le 07/12 à 00:00.
        assertEquals(3, total(appeler("count_appointments", "{'period':'this_week'}")));
        assertEquals(2, total(appeler("count_appointments", "{'period':'next_week'}")));
        assertEquals("2026-12-04T00:00", appeler("count_appointments", "{'period':'yesterday'}")
                .getAsJsonObject("range").get("from").getAsString());
    }

    @Test
    void sansAnneeLHistoriqueUtiliseLAnneeEnCours() {
        JsonObject r = appeler("list_appointments", "{'date_from':'12-03','date_to':'12-03'}");
        assertEquals(1, total(r));
        assertEquals("2026-12-03T00:00", r.getAsJsonObject("range").get("from").getAsString());
    }

    @Test
    void lesAnnulesSontExclusParDefaut() {
        assertEquals(1, total(appeler("count_appointments", "{'doctor':'Dr. Gharbi'}")));
        assertEquals(2, total(appeler("count_appointments", "{'doctor':'M2','status':'ALL'}")));
    }

    @Test
    void lAVenirNeContientQueLePlanifie() {
        JsonObject r = appeler("list_appointments", "{'period':'upcoming','limit':2}");
        assertEquals("TRUNCATED", statut(r));
        assertEquals(4, total(r));
        assertEquals(2, r.getAsJsonArray("rows").size());
    }

    @Test
    void leClassementParMedecinEstTrie() {
        JsonObject r = appeler("count_appointments", "{'period':'this_month','group_by':'doctor'}");
        JsonObject premier = r.getAsJsonArray("rows").get(0).getAsJsonObject();
        assertEquals("Benali Sonia (M1)", premier.get("label").getAsString());
        assertEquals(4, premier.get("count").getAsInt());
        assertEquals("OK", statut(appeler("count_appointments", "{'group_by':'day'}")));
    }

    private String verdict(String arguments) {
        return appeler("check_slot", arguments).get("verdict").getAsString();
    }

    @Test
    void leCreneauTientCompteDesAnnulationsDuPasseEtDuQuartDHeure() {
        assertEquals("AVAILABLE", verdict("{'doctor':'Gharbi','date':'12-12','time':'10:00'}"));
        assertEquals("OCCUPIED", verdict("{'doctor':'Gharbi','date':'2026-12-12','time':'11:00'}"));
        assertEquals("NOT_BOOKABLE", verdict("{'doctor':'Gharbi','date':'2026-12-12','time':'10:10'}"));
        assertEquals("NOT_BOOKABLE", verdict("{'doctor':'Gharbi','date':'2026-12-05','time':'14:45'}"));
        // Sans année et déjà passé : prochaine occurrence.
        assertTrue(appeler("check_slot", "{'doctor':'Gharbi','date':'12-03','time':'9:00'}")
                .get("date_heure").getAsString().startsWith("2027-12-03"));
    }

    @Test
    void leCreneauVerifieAussiLePatient() {
        // Le médecin M2 est libre le 06/12 à 00:00, mais le patient est pris chez M1.
        JsonObject r = appeler("check_slot",
                "{'doctor':'Gharbi','patient_name':'Mejri','date':'2026-12-06','time':'00:00'}");
        assertEquals("OCCUPIED", r.get("verdict").getAsString());
        assertEquals("FREE", r.getAsJsonArray("rows").get(0).getAsJsonObject().get("state").getAsString());
        assertEquals("OCCUPIED", r.getAsJsonArray("rows").get(1).getAsJsonObject().get("state").getAsString());
        assertEquals("AVAILABLE", verdict("{'patient_name':'Amel','date':'2026-12-12','time':'10:00'}"));
    }

    @Test
    void lesResultatsVidesEtLesErreursSontDistingues() {
        assertEquals("NO_MATCH", statut(appeler("list_appointments", "{'patient_name':'Inconnu'}")));
        assertEquals("NO_MATCH", statut(appeler("list_appointments", "{'date_from':'2020-01-01','date_to':'2020-01-02'}")));
        for (String[] cas : new String[][] {
            {"drop_table", "{}"},
            {"list_appointments", "{'sql':'SELECT 1'}"},
            {"list_appointments", "{'period':'someday'}"},
            {"list_appointments", "{'period':'today','date_from':'2026-12-01'}"},
            {"list_appointments", "{'limit':5000}"},
            {"list_appointments", "{'birth_year':1990}"},
            {"find_patients", "{}"},
            {"find_patients", "{'name':'a'}"},
            {"find_doctors", "{'query':{'x':1}}"},
            {"check_slot", "{'date':'2026-12-12','time':'10:00'}"},
            {"check_slot", "{'doctor':'Gharbi','date':'02-30','time':'10:00'}"},
        }) {
            assertEquals("INVALID_ARGUMENT", statut(appeler(cas[0], cas[1])), cas[0] + cas[1]);
        }
    }

    @Test
    void lesMedecinsSontTrouvesSansAccentsEtSansTelephone() {
        JsonObject r = appeler("find_doctors", "{'query':'pediatrie'}");
        assertEquals(1, r.get("count").getAsInt());
        assertFalse(r.toString().contains("71000002"));
        assertEquals(2, appeler("find_doctors", "{}").get("count").getAsInt());
    }

    @Test
    void uneBaseAbsenteDonneUneErreurLisible() {
        AssistantTools sansBase = new AssistantTools(
                new ReadOnlyDatabase(dossier.resolve("absent.db"), java.time.Duration.ofSeconds(1)),
                AssistantConfig.depuis(new Properties()), Clock.systemUTC());
        assertEquals("ERROR", statut(sansBase.executer("find_doctors", new JsonObject())));
    }
}
