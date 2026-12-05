// src/test/java/com/cabinetmedical/ai/AssistantConfigTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AssistantConfigTest {

    private static AssistantConfig avec(String cle, String valeur) {
        Properties proprietes = new Properties();
        proprietes.setProperty(cle, valeur);
        return AssistantConfig.depuis(proprietes);
    }

    @Test
    void sansFichierLesValeursParDefautSAppliquent(@TempDir Path dossier) {
        AssistantConfig config = AssistantConfig.charger(dossier.resolve("absent.properties"));
        assertEquals("qwen3:4b-instruct", config.model());
        assertEquals(ZoneId.of("Africa/Tunis"), config.timezone());
        assertEquals(120, config.requestTimeout().toSeconds());
    }

    @Test
    void leFichierRemplaceLesValeurs(@TempDir Path dossier) throws IOException {
        Path fichier = Files.writeString(dossier.resolve("assistant.properties"), "ollama.model=autre:1b\n");
        assertEquals("autre:1b", AssistantConfig.charger(fichier).model());
    }

    @Test
    void lExempleCorrespondAuxValeursParDefaut() {
        assertEquals(AssistantConfig.depuis(new Properties()),
                AssistantConfig.charger(Path.of("assistant.properties.example")));
    }

    @Test
    void seulesLesAdressesLocalesSontAcceptees() {
        avec("ollama.url", "http://127.0.0.1:11434/");
        avec("ollama.url", "http://[::1]:11434");
        for (String url : new String[] {"http://example.com:11434", "http://192.168.1.10:11434",
                "https://localhost:11434", "http://localhost.example.com", "http://localhost@example.com",
                "http://localhost:11434/chemin", "localhost:11434"}) {
            assertThrows(IllegalArgumentException.class, () -> avec("ollama.url", url), url);
        }
    }

    @Test
    void lesValeursInvalidesSontRefusees() {
        assertThrows(IllegalArgumentException.class, () -> avec("timezone", "Mars/Olympus"));
        assertThrows(IllegalArgumentException.class, () -> avec("max.rows", "0"));
        assertThrows(IllegalArgumentException.class, () -> avec("num.ctx", "beaucoup"));
        assertThrows(IllegalArgumentException.class, () -> avec("ollama.model", "  "));
        assertThrows(IllegalArgumentException.class, () -> avec("olama.model", "faute de frappe"));
    }
}
