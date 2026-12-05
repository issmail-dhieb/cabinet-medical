// src/test/java/com/cabinetmedical/ai/AssistantGuardMarkdownTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssistantGuardMarkdownTest {

    @Test
    void retireLeGrasMarkdown() {
        assertEquals("Le médecin est tata titit (1234), avec 2 rendez-vous.",
                AssistantGuard.nettoyerMarkdown("Le médecin est **tata titit (1234)**, avec 2 rendez-vous."));
    }

    @Test
    void retireLeSoulignementMarkdown() {
        assertEquals("Total : 3", AssistantGuard.nettoyerMarkdown("__Total__ : 3"));
    }

    @Test
    void laisseUnTexteSansMarkdownInchange() {
        String texte = "Il y a 3 rendez-vous (2 le 07/12/2026 à 10:00).";
        assertEquals(texte, AssistantGuard.nettoyerMarkdown(texte));
    }

    @Test
    void accepteUnTexteNul() {
        assertNull(AssistantGuard.nettoyerMarkdown(null));
    }

    @Test
    void corrigerNettoieAussiQuandAucuneRequeteN_aEuLieu() {
        assertEquals("Je suis en lecture seule.",
                AssistantGuard.corriger("Je suis **en lecture seule**.", List.<AssistantResult.ResultatOutil>of()));
    }

    @Test
    void corrigerNettoieUneReponseCoherenteAvecLesDonnees() {
        JsonObject resultat = new JsonObject();
        resultat.addProperty("status", "OK");
        resultat.addProperty("total_count", 3);
        List<AssistantResult.ResultatOutil> outils =
                List.of(new AssistantResult.ResultatOutil("count_appointments", new JsonObject(), resultat));
        assertEquals("Il y a 3 rendez-vous.", AssistantGuard.corriger("Il y a **3** rendez-vous.", outils));
    }
}
