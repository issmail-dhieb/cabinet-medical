// src/test/java/com/cabinetmedical/ai/ModeleScripte.java
package com.cabinetmedical.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Faux modèle pour les tests : renvoie des réponses écrites à l'avance, dans l'ordre, et garde
 * les messages reçus à chaque appel.
 */
final class ModeleScripte implements AssistantService.Modele {

    private final Deque<Object> reponses = new ArrayDeque<>();
    final List<List<ChatMessage>> appels = new ArrayList<>();
    JsonArray dernieresDefinitions;

    /** Le modèle répond par du texte. */
    ModeleScripte repond(String texte) {
        reponses.add(new ChatMessage("assistant", texte, List.of(), null));
        return this;
    }

    /** Le modèle demande un outil (appel structuré). */
    ModeleScripte appelle(String outil, JsonObject arguments) {
        return appelleEnsemble(new ChatMessage.ToolCall(outil, arguments));
    }

    /** Le modèle demande plusieurs outils dans la même réponse. */
    ModeleScripte appelleEnsemble(ChatMessage.ToolCall... appelsDemandes) {
        reponses.add(new ChatMessage("assistant", "", List.of(appelsDemandes), null));
        return this;
    }

    /** Le modèle est en panne. */
    ModeleScripte echoue(OllamaException erreur) {
        reponses.add(erreur);
        return this;
    }

    @Override
    public ChatMessage discuter(List<ChatMessage> messages, JsonArray outils) throws OllamaException {
        appels.add(messages);
        dernieresDefinitions = outils;
        Object suivante = reponses.poll();
        if (suivante == null) {
            throw new AssertionError("Le modèle a été appelé plus de fois que prévu.");
        }
        if (suivante instanceof OllamaException erreur) {
            throw erreur;
        }
        return (ChatMessage) suivante;
    }

    /** Arguments à partir de paires nom, valeur (texte). */
    static JsonObject arguments(String... paires) {
        JsonObject json = new JsonObject();
        for (int i = 0; i + 1 < paires.length; i += 2) {
            json.addProperty(paires[i], paires[i + 1]);
        }
        return json;
    }
}
