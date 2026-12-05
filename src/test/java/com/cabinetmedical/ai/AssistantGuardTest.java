// src/test/java/com/cabinetmedical/ai/AssistantGuardTest.java
package com.cabinetmedical.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssistantGuardTest {

    private static List<AssistantResult.ResultatOutil> resultat(String json) {
        JsonObject objet = JsonParser.parseString(json).getAsJsonObject();
        return List.of(new AssistantResult.ResultatOutil("count_appointments", new JsonObject(), objet));
    }

    private static final String TOTAL_3 = "{\"status\":\"OK\",\"total_count\":3,\"count\":0}";

    @Test
    void remplaceUneReponseQuiContreditLaBase() {
        String modele = "Aucun rendez-vous planifié ce mois-ci. Le total des rendez-vous planifiés est de 3.";
        String corrige = AssistantGuard.corriger(modele, resultat(TOTAL_3));
        assertTrue(corrige.contains("3 rendez-vous"));
        assertFalse(corrige.toLowerCase().contains("aucun"));
    }

    @Test
    void laisseUneReponseCoherenteInchangee() {
        String modele = "Il y a 3 rendez-vous ce mois-ci.";
        assertEquals(modele, AssistantGuard.corriger(modele, resultat(TOTAL_3)));
    }

    @Test
    void laisseAucunRendezVousQuandLeTotalEstZero() {
        String modele = "Aucun rendez-vous planifié pour demain.";
        assertEquals(modele, AssistantGuard.corriger(modele,
                resultat("{\"status\":\"NO_MATCH\",\"total_count\":0}")));
    }

    @Test
    void ignoreLesAccentsEtLesApostrophesTypographiques() {
        String corrige = AssistantGuard.corriger("Il n\u2019y a PAS DE rendez-vous.", resultat(TOTAL_3));
        assertTrue(corrige.contains("3 rendez-vous"));
    }

    @Test
    void neToucheJamaisAucunRendezVousAnnule() {
        String modele = "Aucun rendez-vous annulé cette semaine.";
        assertEquals(modele, AssistantGuard.corriger(modele, resultat(TOTAL_3)));
    }

    @Test
    void laisseLaReponseQuandAucuneRequeteN_aEuLieu() {
        String modele = "Aucun rendez-vous.";
        assertEquals(modele, AssistantGuard.corriger(modele, List.of()));
    }

    @Test
    void utiliseLeDernierTotalDisponible() {
        List<AssistantResult.ResultatOutil> deux = new java.util.ArrayList<>(resultat(TOTAL_3));
        deux.addAll(resultat("{\"status\":\"NO_MATCH\",\"total_count\":0}"));
        String modele = "Aucun rendez-vous pour ce médecin.";
        assertEquals(modele, AssistantGuard.corriger(modele, deux));
    }

    @Test
    void accepteUneReponseNulle() {
        assertNull(AssistantGuard.corriger(null, resultat(TOTAL_3)));
    }
}
