// src/main/java/com/cabinetmedical/ai/AssistantException.java
package com.cabinetmedical.ai;

/** Échec d'une demande à l'assistant. Le message est en français et peut être affiché tel quel. */
public class AssistantException extends Exception {

    private static final long serialVersionUID = 1L;

    public enum Type { QUESTION_INVALIDE, MODELE_INDISPONIBLE, APPEL_OUTIL_ILLISIBLE, TROP_DE_TOURS, ANNULE }

    private final Type type;

    public AssistantException(Type type, String message, Throwable cause) {
        super(message, cause);
        this.type = type;
    }

    public AssistantException(Type type, String message) {
        this(type, message, null);
    }

    public Type getType() {
        return type;
    }
}
