// src/main/java/com/cabinetmedical/ai/OllamaClient.java
package com.cabinetmedical.ai;

import com.cabinetmedical.ai.OllamaException.Type;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Client HTTP du serveur Ollama local. Les appels sont bloquants : ne jamais les
 * lancer sur le fil JavaFX. Ni les questions ni les réponses ne sont journalisées.
 */
public class OllamaClient {

    private static final Logger JOURNAL = Logger.getLogger(OllamaClient.class.getName());
    private static final Duration DELAI_CONNEXION = Duration.ofSeconds(5);

    private final AssistantConfig config;
    private final HttpClient http;

    public OllamaClient(AssistantConfig config) {
        this.config = config;
        // Aucun proxy et aucune redirection : la requête reste sur la machine.
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .proxy(HttpClient.Builder.NO_PROXY)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(DELAI_CONNEXION)
                .build();
    }

    /** Vérifie que le serveur répond et que le modèle est installé ; renvoie la version d'Ollama. */
    public String verifierDisponibilite() throws OllamaException {
        String version = texte(envoyer(requete("/api/version").GET()), "version");
        JsonElement modeles = envoyer(requete("/api/tags").GET()).get("models");
        if (modeles == null || !modeles.isJsonArray()) {
            throw invalide();
        }
        String attendu = config.model().contains(":") ? config.model() : config.model() + ":latest";
        for (JsonElement modele : modeles.getAsJsonArray()) {
            if (modele.isJsonObject() && attendu.equals(texte(modele.getAsJsonObject(), "name"))) {
                return version;
            }
        }
        throw modeleAbsent();
    }

    /**
     * Envoie la conversation et renvoie la réponse du modèle.
     *
     * @param outils définitions des outils au format Ollama (peut être vide)
     */
    public ChatMessage discuter(List<ChatMessage> messages, JsonArray outils) throws OllamaException {
        JsonObject corps = new JsonObject();
        corps.addProperty("model", config.model());
        corps.addProperty("stream", false);
        corps.addProperty("think", false);
        corps.addProperty("keep_alive", config.keepAlive());
        JsonObject options = new JsonObject();
        options.addProperty("num_ctx", config.numCtx());
        options.addProperty("temperature", 0);
        corps.add("options", options);
        JsonArray liste = new JsonArray();
        messages.forEach(message -> liste.add(enJson(message)));
        corps.add("messages", liste);
        if (outils != null && !outils.isEmpty()) {
            corps.add("tools", outils);
        }

        long debut = System.nanoTime();
        JsonObject reponse = envoyer(requete("/api/chat")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(corps.toString(), StandardCharsets.UTF_8)));
        JOURNAL.info(() -> "Réponse du modèle " + config.model() + " en "
                + Duration.ofNanos(System.nanoTime() - debut).toMillis() + " ms"
                + " (lecture du prompt : " + nombre(reponse, "prompt_eval_count") + " jetons en "
                + millisecondes(reponse, "prompt_eval_duration") + " ms ; génération : "
                + nombre(reponse, "eval_count") + " jetons en "
                + millisecondes(reponse, "eval_duration") + " ms)");
        return lireMessage(reponse);
    }

    /** Valeur numérique d'un champ de la réponse d'Ollama ("?" si absent). Jamais de texte utilisateur. */
    private static String nombre(JsonObject reponse, String champ) {
        JsonElement valeur = reponse.get(champ);
        return valeur != null && valeur.isJsonPrimitive() && valeur.getAsJsonPrimitive().isNumber()
                ? String.valueOf(valeur.getAsLong()) : "?";
    }

    /** Durée en millisecondes d'un champ donné en nanosecondes ("?" si absent). */
    private static String millisecondes(JsonObject reponse, String champ) {
        JsonElement valeur = reponse.get(champ);
        return valeur != null && valeur.isJsonPrimitive() && valeur.getAsJsonPrimitive().isNumber()
                ? String.valueOf(valeur.getAsLong() / 1_000_000L) : "?";
    }

    private HttpRequest.Builder requete(String chemin) {
        return HttpRequest.newBuilder(config.ollamaUrl().resolve(chemin)).timeout(config.requestTimeout());
    }

    private JsonObject envoyer(HttpRequest.Builder requete) throws OllamaException {
        HttpResponse<String> reponse;
        try {
            reponse = http.send(requete.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            // HttpConnectTimeoutException en fait partie : le serveur ne répond pas à temps.
            throw new OllamaException(Type.DELAI_DEPASSE, "Le modèle local a mis trop de temps à répondre.", e);
        } catch (IOException e) {
            throw new OllamaException(Type.INJOIGNABLE,
                    "Impossible de joindre Ollama. Vérifiez qu'il est démarré.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OllamaException(Type.ANNULE, "Demande annulée.", e);
        }
        if (reponse.statusCode() == 404) {
            throw modeleAbsent();
        }
        if (reponse.statusCode() != 200) {
            JOURNAL.warning("Ollama a répondu avec le code " + reponse.statusCode());
            throw new OllamaException(Type.ERREUR_SERVEUR,
                    "Ollama a signalé une erreur (code " + reponse.statusCode() + ").");
        }
        try {
            JsonElement json = JsonParser.parseString(reponse.body());
            if (!json.isJsonObject()) {
                throw invalide();
            }
            return json.getAsJsonObject();
        } catch (JsonParseException e) {
            throw invalide();
        }
    }

    private static JsonObject enJson(ChatMessage message) {
        JsonObject json = new JsonObject();
        json.addProperty("role", message.role());
        json.addProperty("content", message.content());
        if (message.toolName() != null) {
            json.addProperty("tool_name", message.toolName());
        }
        if (!message.toolCalls().isEmpty()) {
            JsonArray appels = new JsonArray();
            for (ChatMessage.ToolCall appel : message.toolCalls()) {
                JsonObject fonction = new JsonObject();
                fonction.addProperty("name", appel.name());
                fonction.add("arguments", appel.arguments());
                JsonObject element = new JsonObject();
                element.addProperty("type", "function");
                element.add("function", fonction);
                appels.add(element);
            }
            json.add("tool_calls", appels);
        }
        return json;
    }

    private static ChatMessage lireMessage(JsonObject reponse) throws OllamaException {
        JsonElement element = reponse.get("message");
        if (element == null || !element.isJsonObject()) {
            throw invalide();
        }
        JsonObject message = element.getAsJsonObject();
        String contenu = sansRaisonnement(texte(message, "content"));
        List<ChatMessage.ToolCall> appels = new ArrayList<>();
        JsonElement liste = message.get("tool_calls");
        if (liste != null && !liste.isJsonNull()) {
            if (!liste.isJsonArray()) {
                throw invalide();
            }
            for (JsonElement appel : liste.getAsJsonArray()) {
                appels.add(lireAppel(appel));
            }
        }
        if (appels.isEmpty() && contenu.isBlank()) {
            throw invalide();
        }
        return new ChatMessage("assistant", contenu, appels, null);
    }

    /** Certains modèles écrivent leur raisonnement avant la réponse : on ne garde que la réponse. */
    private static String sansRaisonnement(String contenu) {
        int fin = contenu.lastIndexOf("</think>");
        return fin < 0 ? contenu : contenu.substring(fin + "</think>".length()).strip();
    }

    private static ChatMessage.ToolCall lireAppel(JsonElement appel) throws OllamaException {
        if (!appel.isJsonObject()) {
            throw invalide();
        }
        JsonElement fonction = appel.getAsJsonObject().get("function");
        if (fonction == null || !fonction.isJsonObject()) {
            throw invalide();
        }
        String nom = texte(fonction.getAsJsonObject(), "name");
        JsonElement arguments = fonction.getAsJsonObject().get("arguments");
        if (nom.isBlank() || (arguments != null && !arguments.isJsonObject())) {
            throw invalide();
        }
        return new ChatMessage.ToolCall(nom, arguments == null ? new JsonObject() : arguments.getAsJsonObject());
    }

    /** Valeur texte d'un champ, ou chaîne vide s'il est absent ou d'un autre type. */
    private static String texte(JsonObject objet, String champ) {
        JsonElement valeur = objet.get(champ);
        return valeur != null && valeur.isJsonPrimitive() && valeur.getAsJsonPrimitive().isString()
                ? valeur.getAsString() : "";
    }

    private OllamaException modeleAbsent() {
        return new OllamaException(Type.MODELE_ABSENT,
                "Le modèle " + config.model() + " est introuvable. Lancez : ollama pull " + config.model());
    }

    private static OllamaException invalide() {
        return new OllamaException(Type.REPONSE_INVALIDE, "Le modèle local a renvoyé une réponse illisible.");
    }
}
