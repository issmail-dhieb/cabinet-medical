// src/main/java/com/cabinetmedical/ai/ReadOnlyDatabase.java
package com.cabinetmedical.ai;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.sqlite.ProgressHandler;
import org.sqlite.SQLiteConfig;

/**
 * Accès en LECTURE SEULE à la base, réservé à l'assistant. SQLite n'a pas de comptes
 * utilisateurs : le fichier est ouvert en lecture seule et PRAGMA query_only est activé.
 */
public class ReadOnlyDatabase {

    /** Transforme la ligne courante du résultat en objet. */
    @FunctionalInterface
    public interface Lecteur<T> {
        T lire(ResultSet resultat) throws SQLException;
    }

    private static final int ATTENTE_VERROU_MS = 2000;
    private static final int INSTRUCTIONS_ENTRE_CONTROLES = 1000;

    private final Path fichier;
    private final Duration delaiMaximal;

    public ReadOnlyDatabase(Path fichier, Duration delaiMaximal) {
        this.fichier = fichier.toAbsolutePath();
        this.delaiMaximal = delaiMaximal;
    }

    Connection ouvrir() throws SQLException {
        if (!Files.isRegularFile(fichier)) {
            throw new SQLException("Base de données introuvable.");
        }
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        config.setBusyTimeout(ATTENTE_VERROU_MS);
        Connection connection = config.createConnection("jdbc:sqlite:" + fichier);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA query_only = ON");
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    /**
     * Exécute une requête constante avec des paramètres liés, et lit au plus
     * {@code maxLignes} lignes. La requête est interrompue après le délai maximal.
     */
    <T> List<T> lire(String requete, int maxLignes, Lecteur<T> lecteur, Object... parametres)
            throws SQLException {
        try (Connection connection = ouvrir()) {
            // Statement.setQueryTimeout de sqlite-jdbc ne borne que l'attente d'un verrou :
            // la durée d'exécution est donc surveillée ici.
            long limite = System.nanoTime() + delaiMaximal.toNanos();
            ProgressHandler.setHandler(connection, INSTRUCTIONS_ENTRE_CONTROLES, new ProgressHandler() {
                @Override
                protected int progress() {
                    return System.nanoTime() > limite ? 1 : 0;
                }
            });
            try (PreparedStatement statement = connection.prepareStatement(requete)) {
                for (int i = 0; i < parametres.length; i++) {
                    statement.setObject(i + 1, parametres[i]);
                }
                statement.setMaxRows(maxLignes);
                List<T> lignes = new ArrayList<>();
                try (ResultSet resultat = statement.executeQuery()) {
                    while (resultat.next()) {
                        lignes.add(lecteur.lire(resultat));
                    }
                }
                return lignes;
            }
        }
    }
}
