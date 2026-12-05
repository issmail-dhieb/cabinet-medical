// src/main/java/com/cabinetmedical/ai/AssistantConfig.java
package com.cabinetmedical.ai;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Properties;
import java.util.Set;

/**
 * Réglages de l'assistant. Le fichier {@code assistant.properties} est facultatif :
 * sans lui, les valeurs par défaut s'appliquent.
 */
public record AssistantConfig(
        URI ollamaUrl,
        String model,
        ZoneId timezone,
        Duration requestTimeout,
        int maxToolRounds,
        int maxRows,
        Duration queryTimeout,
        int numCtx,
        String keepAlive) {

    private static final Set<String> CLES = Set.of(
            "ollama.url", "ollama.model", "timezone", "request.timeout.seconds",
            "max.tool.rounds", "max.rows", "query.timeout.seconds", "num.ctx", "keep.alive");

    // Seules ces adresses sont acceptées : aucune donnée ne doit quitter la machine.
    private static final Set<String> HOTES_LOCAUX = Set.of("localhost", "127.0.0.1", "[::1]");

    public static AssistantConfig charger(Path fichier) {
        Properties proprietes = new Properties();
        if (Files.exists(fichier)) {
            try (Reader lecteur = Files.newBufferedReader(fichier, StandardCharsets.UTF_8)) {
                proprietes.load(lecteur);
            } catch (IOException e) {
                throw new IllegalArgumentException("Impossible de lire " + fichier.getFileName() + ".", e);
            }
        }
        return depuis(proprietes);
    }

    public static AssistantConfig depuis(Properties proprietes) {
        for (String cle : proprietes.stringPropertyNames()) {
            if (!CLES.contains(cle)) {
                throw new IllegalArgumentException("Réglage inconnu : " + cle);
            }
        }
        return new AssistantConfig(
                urlLocale(texte(proprietes, "ollama.url", "http://localhost:11434")),
                texte(proprietes, "ollama.model", "qwen3:4b-instruct"),
                zone(texte(proprietes, "timezone", "Africa/Tunis")),
                Duration.ofSeconds(entier(proprietes, "request.timeout.seconds", 120, 600)),
                entier(proprietes, "max.tool.rounds", 3, 10),
                entier(proprietes, "max.rows", 50, 200),
                Duration.ofSeconds(entier(proprietes, "query.timeout.seconds", 5, 60)),
                entier(proprietes, "num.ctx", 8192, 32768),
                texte(proprietes, "keep.alive", "30m"));
    }

    private static String texte(Properties proprietes, String cle, String defaut) {
        String valeur = proprietes.getProperty(cle, defaut).strip();
        if (valeur.isEmpty()) {
            throw new IllegalArgumentException("Réglage vide : " + cle);
        }
        return valeur;
    }

    private static int entier(Properties proprietes, String cle, int defaut, int maximum) {
        String valeur = texte(proprietes, cle, String.valueOf(defaut));
        try {
            int nombre = Integer.parseInt(valeur);
            if (nombre >= 1 && nombre <= maximum) {
                return nombre;
            }
        } catch (NumberFormatException e) {
            // Même message que pour une valeur hors limites.
        }
        throw new IllegalArgumentException(cle + " doit être un entier entre 1 et " + maximum + ".");
    }

    private static ZoneId zone(String valeur) {
        try {
            return ZoneId.of(valeur);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("Fuseau horaire inconnu : " + valeur, e);
        }
    }

    private static URI urlLocale(String valeur) {
        URI url = URI.create(valeur.endsWith("/") ? valeur.substring(0, valeur.length() - 1) : valeur);
        boolean valide = "http".equalsIgnoreCase(url.getScheme())
                && url.getHost() != null
                && HOTES_LOCAUX.contains(url.getHost().toLowerCase(java.util.Locale.ROOT))
                && url.getUserInfo() == null
                && url.getRawPath().isEmpty()
                && url.getRawQuery() == null
                && url.getRawFragment() == null;
        if (!valide) {
            throw new IllegalArgumentException(
                    "ollama.url doit être une adresse locale, par exemple http://localhost:11434.");
        }
        return url;
    }
}
