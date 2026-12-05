// src/test/java/com/cabinetmedical/ai/OllamaClientTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cabinetmedical.ai.OllamaException.Type;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Faux serveur Ollama sur la boucle locale : aucun modèle n'est nécessaire. */
class OllamaClientTest {

    private HttpServer serveur;
    private final AtomicReference<String> recu = new AtomicReference<>();

    @BeforeEach
    void demarrer() throws IOException {
        serveur = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        serveur.start();
    }

    @AfterEach
    void arreter() {
        serveur.stop(0);
    }

    private void repondre(String chemin, int code, String corps, long attenteMs) {
        serveur.createContext(chemin, echange -> {
            recu.set(new String(echange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                Thread.sleep(attenteMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] octets = corps.getBytes(StandardCharsets.UTF_8);
            echange.sendResponseHeaders(code, octets.length);
            echange.getResponseBody().write(octets);
            echange.close();
        });
    }

    private OllamaClient client() {
        Properties proprietes = new Properties();
        proprietes.setProperty("ollama.url", "http://127.0.0.1:" + serveur.getAddress().getPort());
        proprietes.setProperty("request.timeout.seconds", "1");
        return new OllamaClient(AssistantConfig.depuis(proprietes));
    }

    private ChatMessage discuter() throws OllamaException {
        return client().discuter(List.of(ChatMessage.utilisateur("Bonjour é")), new JsonArray());
    }

    private Type echec() {
        return assertThrows(OllamaException.class, this::discuter).getType();
    }

    @Test
    void lisUneReponseTexteEtEnvoieLesReglages() throws OllamaException {
        repondre("/api/chat", 200, "{\"message\":{\"role\":\"assistant\",\"content\":\"Salut é\"}}", 0);
        assertEquals("Salut é", discuter().content());

        JsonObject envoye = JsonParser.parseString(recu.get()).getAsJsonObject();
        assertEquals("qwen3:4b-instruct", envoye.get("model").getAsString());
        assertFalse(envoye.get("stream").getAsBoolean());
        assertFalse(envoye.get("think").getAsBoolean());
        assertEquals(8192, envoye.getAsJsonObject("options").get("num_ctx").getAsInt());
        assertFalse(envoye.has("tools"));
        assertEquals("Bonjour é",
                envoye.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString());
    }

    @Test
    void retireLeRaisonnementDeLaReponse() throws OllamaException {
        repondre("/api/chat", 200, "{\"message\":{\"content\":\"Okay, ...\\n</think>\\n\\nIl y en a 37.\"}}", 0);
        assertEquals("Il y en a 37.", discuter().content());
    }

    @Test
    void lisUnAppelDOutilEtLeRenvoieDansLaConversation() throws OllamaException {
        repondre("/api/chat", 200, "{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":"
                + "[{\"function\":{\"name\":\"essai\",\"arguments\":{\"x\":\"1\"}}}]}}", 0);
        ChatMessage reponse = discuter();
        assertEquals("essai", reponse.toolCalls().get(0).name());
        assertEquals("1", reponse.toolCalls().get(0).arguments().get("x").getAsString());

        client().discuter(List.of(reponse, ChatMessage.resultatOutil("essai", "ok")), null);
        assertTrue(recu.get().contains("\"tool_calls\""));
        assertTrue(recu.get().contains("\"tool_name\":\"essai\""));
    }

    @Test
    void refuseLesReponsesMalFormees() {
        AtomicReference<String> corps = new AtomicReference<>();
        serveur.createContext("/api/chat", echange -> {
            echange.getRequestBody().readAllBytes();
            byte[] octets = corps.get().getBytes(StandardCharsets.UTF_8);
            echange.sendResponseHeaders(200, octets.length);
            echange.getResponseBody().write(octets);
            echange.close();
        });
        for (String mauvais : new String[] {"pas du json", "{", "[]", "{}", "{\"message\":\"x\"}",
                "{\"message\":{\"content\":\"\"}}",
                "{\"message\":{\"tool_calls\":{}}}",
                "{\"message\":{\"tool_calls\":[{\"function\":{\"arguments\":{}}}]}}",
                "{\"message\":{\"tool_calls\":[{\"function\":{\"name\":\"a\",\"arguments\":\"x\"}}]}}"}) {
            corps.set(mauvais);
            assertEquals(Type.REPONSE_INVALIDE, echec(), mauvais);
        }
    }

    @Test
    void distingueModeleAbsentEtErreurServeur() {
        repondre("/api/chat", 404, "{\"error\":\"model not found\"}", 0);
        assertEquals(Type.MODELE_ABSENT, echec());
        serveur.removeContext("/api/chat");
        repondre("/api/chat", 500, "{\"error\":\"boom\"}", 0);
        assertEquals(Type.ERREUR_SERVEUR, echec());
    }

    @Test
    void signaleUnDelaiDepasse() {
        repondre("/api/chat", 200, "{}", 2500);
        assertEquals(Type.DELAI_DEPASSE, echec());
    }

    @Test
    void signaleUnServeurArrete() {
        OllamaClient client = client();
        serveur.stop(0);
        assertEquals(Type.INJOIGNABLE,
                assertThrows(OllamaException.class, client::verifierDisponibilite).getType());
    }

    @Test
    void verifieLaPresenceDuModele() throws OllamaException {
        repondre("/api/version", 200, "{\"version\":\"0.40.21\"}", 0);
        repondre("/api/tags", 200, "{\"models\":[{\"name\":\"qwen3:4b-instruct\"}]}", 0);
        assertEquals("0.40.21", client().verifierDisponibilite());

        serveur.removeContext("/api/tags");
        repondre("/api/tags", 200, "{\"models\":[{\"name\":\"qwen3:8b\"}]}", 0);
        assertEquals(Type.MODELE_ABSENT,
                assertThrows(OllamaException.class, () -> client().verifierDisponibilite()).getType());
    }
}
