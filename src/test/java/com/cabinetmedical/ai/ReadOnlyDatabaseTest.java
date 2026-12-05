// src/test/java/com/cabinetmedical/ai/ReadOnlyDatabaseTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cabinetmedical.BaseTemporaire;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReadOnlyDatabaseTest {

    @TempDir
    Path dossier;

    private Path fichier;
    private ReadOnlyDatabase base;

    @BeforeEach
    void preparer() throws SQLException {
        BaseTemporaire.creerBaseTemporaire(dossier);
        fichier = dossier.resolve("test_cabinet.db");
        base = new ReadOnlyDatabase(fichier, Duration.ofSeconds(5));
    }

    private static final String[] ECRITURES = {
        "INSERT INTO medecins VALUES ('X','a','b','c','d')",
        "UPDATE medecins SET nom = 'x'",
        "DELETE FROM utilisateurs",
        "DROP TABLE rendez_vous",
        "CREATE TABLE intrus (x)",
        "ALTER TABLE patients ADD COLUMN x TEXT",
    };

    @Test
    void laBaseRefuseToutesLesEcrituresEtResteIdentique() throws SQLException, IOException {
        byte[] avant = Files.readAllBytes(fichier);
        try (Connection connection = base.ouvrir(); Statement statement = connection.createStatement()) {
            for (String ecriture : ECRITURES) {
                assertThrows(SQLException.class, () -> statement.execute(ecriture), ecriture);
            }
        }
        assertArrayEquals(avant, Files.readAllBytes(fichier));
    }

    @Test
    void lOuvertureEnLectureSeuleSuffitMemeSansQueryOnly() throws SQLException, IOException {
        byte[] avant = Files.readAllBytes(fichier);
        try (Connection connection = base.ouvrir(); Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA query_only = OFF");
            for (String ecriture : ECRITURES) {
                assertThrows(SQLException.class, () -> statement.execute(ecriture), ecriture);
            }
            assertThrows(SQLException.class, () -> {
                statement.execute("PRAGMA writable_schema = ON");
                statement.execute("UPDATE sqlite_master SET sql = sql");
            });
        }
        assertArrayEquals(avant, Files.readAllBytes(fichier));
    }

    @Test
    void unFichierAbsentNEstPasCree() {
        Path absent = dossier.resolve("absent.db");
        ReadOnlyDatabase autre = new ReadOnlyDatabase(absent, Duration.ofSeconds(1));
        assertThrows(SQLException.class, autre::ouvrir);
        assertFalse(Files.exists(absent));
    }

    @Test
    void uneRequeteTropLongueEstInterrompue() {
        ReadOnlyDatabase rapide = new ReadOnlyDatabase(fichier, Duration.ofMillis(200));
        String sansFin = "WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM n) "
                + "SELECT COUNT(*) FROM n";
        assertThrows(SQLException.class, () -> rapide.lire(sansFin, 1, r -> r.getInt(1)));
    }

    @Test
    void leNombreDeLignesEstLimiteEtLesParametresSontLies() throws SQLException {
        assertEquals(List.of(1, 2), base.lire(
                "WITH n(x) AS (VALUES (1),(2),(3)) SELECT x FROM n", 2, r -> r.getInt(1)));
        String piege = "'; DROP TABLE patients; --";
        assertEquals(List.of(piege), base.lire("SELECT ?", 1, r -> r.getString(1), piege));
    }

    @Test
    void lesRequetesSontDesLecturesQuiIgnorentLesComptes() throws ReflectiveOperationException {
        int nombre = 0;
        for (Field champ : RequetesLecture.class.getDeclaredFields()) {
            if (champ.getType() != String.class || !Modifier.isStatic(champ.getModifiers())
                    || champ.getName().equals("FILTRE")) {
                continue;
            }
            champ.setAccessible(true);
            String requete = ((String) champ.get(null)).toLowerCase(java.util.Locale.ROOT);
            assertTrue(requete.startsWith("select "), champ.getName());
            assertFalse(requete.matches("(?s).*\\b(utilisateurs|sqlite_master|insert|update|delete|drop|"
                    + "alter|create|attach|pragma|replace)\\b.*"), champ.getName());
            nombre++;
        }
        assertTrue(nombre >= 10);
    }
}
