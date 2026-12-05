// src/main/java/com/cabinetmedical/ai/ChatMessage.java
package com.cabinetmedical.ai;

import com.google.gson.JsonObject;
import java.util.List;

/** Un message de la conversation avec le modèle. */
public record ChatMessage(String role, String content, List<ToolCall> toolCalls, String toolName) {

    /** Demande d'outil formulée par le modèle. À valider avant toute exécution. */
    public record ToolCall(String name, JsonObject arguments) {
    }

    public ChatMessage {
        content = content == null ? "" : content;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static ChatMessage systeme(String contenu) {
        return new ChatMessage("system", contenu, List.of(), null);
    }

    public static ChatMessage utilisateur(String contenu) {
        return new ChatMessage("user", contenu, List.of(), null);
    }

    public static ChatMessage resultatOutil(String nomOutil, String contenu) {
        return new ChatMessage("tool", contenu, List.of(), nomOutil);
    }
}
