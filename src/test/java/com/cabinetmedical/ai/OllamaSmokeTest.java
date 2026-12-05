// src/test/java/com/cabinetmedical/ai/OllamaSmokeTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Essai avec le vrai modèle, ignoré par défaut. Aucune donnée de patient.
 * Lancement : mvn test "-Dtest=OllamaSmokeTest" "-Dollama.smoke=true"
 */
@EnabledIfSystemProperty(named = "ollama.smoke", matches = "true")
class OllamaSmokeTest {

    @Test
    void allerRetourAvecUnOutilFactice() throws OllamaException {
        AssistantConfig config = AssistantConfig.charger(Path.of("assistant.properties"));
        OllamaClient client = new OllamaClient(config);
        System.out.println("Ollama " + client.verifierDisponibilite() + ", modèle " + config.model());

        JsonArray outils = JsonParser.parseString("""
                [{"type":"function","function":{
                  "name":"nombre_de_chaises",
                  "description":"Renvoie le nombre de chaises d'une salle.",
                  "parameters":{"type":"object",
                    "properties":{"salle":{"type":"string","description":"Nom de la salle"}},
                    "required":["salle"]}}}]
                """).getAsJsonArray();
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.systeme("Réponds en français. Utilise l'outil pour connaître les chiffres."));
        messages.add(ChatMessage.utilisateur("Combien de chaises y a-t-il dans la salle Jasmin ?"));

        long debut = System.nanoTime();
        ChatMessage demande = client.discuter(messages, outils);
        System.out.printf("1er appel : %d s%n", (System.nanoTime() - debut) / 1_000_000_000);
        assertEquals(1, demande.toolCalls().size(), "Réponse sans appel d'outil : " + demande.content());
        assertEquals("nombre_de_chaises", demande.toolCalls().get(0).name());
        System.out.println("Arguments : " + demande.toolCalls().get(0).arguments());

        messages.add(demande);
        messages.add(ChatMessage.resultatOutil("nombre_de_chaises", "{\"chaises\":37}"));
        debut = System.nanoTime();
        ChatMessage reponse = client.discuter(messages, outils);
        System.out.printf("2e appel : %d s%n", (System.nanoTime() - debut) / 1_000_000_000);
        System.out.println("Réponse : " + reponse.content());
        assertTrue(reponse.content().contains("37"));
    }
}
