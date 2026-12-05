// src/main/java/com/cabinetmedical/ai/OllamaException.java
package com.cabinetmedical.ai;

/** Échec du modèle local. Le message est en français et peut être affiché tel quel. */
public class OllamaException extends Exception {

    private static final long serialVersionUID = 1L;

    public enum Type { INJOIGNABLE, DELAI_DEPASSE, MODELE_ABSENT, ERREUR_SERVEUR, REPONSE_INVALIDE, ANNULE }

    private final Type type;

    public OllamaException(Type type, String message, Throwable cause) {
        super(message, cause);
        this.type = type;
    }

    public OllamaException(Type type, String message) {
        this(type, message, null);
    }

    public Type getType() {
        return type;
    }
}
