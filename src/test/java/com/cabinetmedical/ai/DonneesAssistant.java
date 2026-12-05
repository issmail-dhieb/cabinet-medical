// src/test/java/com/cabinetmedical/ai/DonneesAssistant.java
package com.cabinetmedical.ai;

import com.cabinetmedical.BaseTemporaire;
import com.cabinetmedical.database.DatabaseConnection;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Properties;

/**
 * Données INVENTÉES dans une base temporaire (jamais cabinet_medical.db), partagées par les tests
 * d'intégration et le test sur le vrai modèle. « Maintenant » : samedi 05/12/2026 à 15:00 (Tunis).
 */
final class DonneesAssistant {

    static final Clock HORLOGE = Clock.fixed(Instant.parse("2026-12-05T14:00:00Z"), ZoneOffset.UTC);

    private DonneesAssistant() {
    }

    static AssistantTools outils(Path dossier) throws SQLException {
        DatabaseConnection connexion = BaseTemporaire.creerBaseTemporaire(dossier);
        try (Connection connection = connexion.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO medecins VALUES ('M1','Benali','Sonia','Cardiologie','71000001')");
            statement.execute("INSERT INTO medecins VALUES ('M2','Gharbi','Karim','Pédiatrie','71000002')");
            statement.execute("INSERT INTO patients VALUES ('20111111','Mejri','Ahmed','1980-03-01')");
            statement.execute("INSERT INTO patients VALUES ('20222222','Saidi','Ahmed','1995-07-09')");
            statement.execute("INSERT INTO patients VALUES ('20333333','Haddad','Amel','2001-01-20')");
        }
        BaseTemporaire.insererRendezVousPatient(connexion, "M1", "20111111", "2026-12-03T09:00", "EFFECTUE");
        BaseTemporaire.insererRendezVousPatient(connexion, "M1", "20111111", "2026-12-06T00:00", "PLANIFIE");
        BaseTemporaire.insererRendezVousPatient(connexion, "M1", "20222222", "2026-12-06T23:45", "PLANIFIE");
        BaseTemporaire.insererRendezVousPatient(connexion, "M1", "20333333", "2026-12-07T00:00", "PLANIFIE");
        BaseTemporaire.insererRendezVousPatient(connexion, "M2", "20333333", "2026-12-12T10:00", "ANNULE");
        BaseTemporaire.insererRendezVousPatient(connexion, "M2", "20111111", "2026-12-12T11:00", "PLANIFIE");
        return new AssistantTools(
                new ReadOnlyDatabase(dossier.resolve("test_cabinet.db"), Duration.ofSeconds(5)),
                configuration(), HORLOGE);
    }

    static AssistantConfig configuration() {
        return AssistantConfig.depuis(new Properties());
    }
}
