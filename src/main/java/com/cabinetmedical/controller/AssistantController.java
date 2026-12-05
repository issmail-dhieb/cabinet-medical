// src/main/java/com/cabinetmedical/controller/AssistantController.java
package com.cabinetmedical.controller;

import com.cabinetmedical.ai.AssistantException;
import com.cabinetmedical.ai.AssistantResult;
import com.cabinetmedical.ai.AssistantService;
import com.cabinetmedical.view.AssistantView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.concurrent.Task;
import javafx.util.Duration;

/**
 * Relie la section « Assistant » à AssistantService. La demande (lente : modèle local) tourne sur un fil
 * séparé pour ne jamais figer la fenêtre ; elle peut être annulée, et s'arrête d'elle-même après
 * {@value #DELAI_MAXIMUM_SECONDES} secondes. Une seule demande à la fois. Aucune règle métier ni SQL ici.
 * Ni la question ni la réponse ne sont journalisées.
 */
public class AssistantController {

    private static final Logger JOURNAL = Logger.getLogger(AssistantController.class.getName());
    static final int DELAI_MAXIMUM_SECONDES = 180;

    private final AssistantView vue;
    private final AssistantService service;     // null si l'assistant est indisponible
    private final String nomModele;
    private final String messageIndisponible;
    private final ExecutorService executeur = Executors.newSingleThreadExecutor(travail -> {
        Thread fil = new Thread(travail, "assistant");
        fil.setDaemon(true);
        return fil;
    });

    private Task<AssistantResult> tacheEnCours;
    private Timeline chronometre;
    private PauseTransition delaiMaximum;
    private String motifAnnulation;
    private long secondesEcoulees;

    /** Assistant utilisable. */
    public AssistantController(AssistantView vue, AssistantService service, String nomModele) {
        this.vue = vue;
        this.service = service;
        this.nomModele = nomModele;
        this.messageIndisponible = null;
        brancherActions();
    }

    /** Assistant indisponible (par exemple réglages invalides) : l'écran l'explique et reste bloqué. */
    public AssistantController(AssistantView vue, String messageIndisponible) {
        this.vue = vue;
        this.service = null;
        this.nomModele = "";
        this.messageIndisponible = messageIndisponible;
        brancherActions();
    }

    /** À appeler à chaque ouverture de la section. Une demande en cours n'est pas interrompue. */
    public void ouvrir() {
        if (tacheEnCours != null) {
            return;
        }
        if (service == null) {
            vue.afficherIndisponible(messageIndisponible);
        } else {
            vue.reinitialiser(nomModele);
        }
    }

    /** À appeler à la déconnexion : arrête la demande en cours et efface la réponse (données de patients). */
    public void fermer() {
        Task<AssistantResult> tache = tacheEnCours;
        tacheEnCours = null;
        arreterChronometres();
        if (tache != null) {
            tache.cancel(true);
        }
        ouvrir();
    }

    private void brancherActions() {
        vue.setOnValidation(this::demander);
        vue.getBoutonDemander().setOnAction(evenement -> demander());
        vue.getBoutonAnnuler().setOnAction(evenement -> annuler("Demande annulée."));
    }

    // ---------- Demande ----------

    private void demander() {
        if (service == null || tacheEnCours != null) {
            return;
        }
        String question = vue.getQuestion().strip();
        if (question.isEmpty()) {
            vue.afficherErreur("Posez une question.");
            return;
        }
        vue.effacerMessage();
        vue.effacerResultat();

        Task<AssistantResult> tache = new Task<>() {
            @Override
            protected AssistantResult call() throws Exception {
                return service.demander(question);
            }
        };
        tache.setOnSucceeded(evenement -> terminer(tache, () -> vue.afficherReponse(tache.getValue())));
        tache.setOnFailed(evenement -> terminer(tache, () -> vue.afficherErreur(messageErreur(tache.getException()))));
        tache.setOnCancelled(evenement -> terminer(tache, () -> {
            if (motifAnnulation != null) {
                vue.afficherInfo(motifAnnulation);
            }
        }));

        tacheEnCours = tache;
        motifAnnulation = null;
        demarrerChronometres();
        executeur.execute(tache);
    }

    private void annuler(String motif) {
        Task<AssistantResult> tache = tacheEnCours;
        if (tache != null) {
            motifAnnulation = motif;
            tache.cancel(true);
        }
    }

    /** Fin d'une demande (sur le fil JavaFX). Ignore les tâches déjà abandonnées par fermer(). */
    private void terminer(Task<AssistantResult> tache, Runnable affichage) {
        if (tache != tacheEnCours) {
            return;
        }
        tacheEnCours = null;
        arreterChronometres();
        vue.finAttente();
        affichage.run();
        vue.focuserQuestion();
    }

    private static String messageErreur(Throwable erreur) {
        if (erreur instanceof AssistantException) {
            return erreur.getMessage();
        }
        // Seul le type de l'erreur est journalisé : jamais la question, la réponse ni des données de patient.
        JOURNAL.log(Level.WARNING, "Erreur inattendue de l'assistant : {0}",
                erreur == null ? "inconnue" : erreur.getClass().getName());
        return "Une erreur inattendue est survenue. Réessayez dans un instant.";
    }

    // ---------- Chronomètres ----------

    private void demarrerChronometres() {
        secondesEcoulees = 0;
        vue.afficherAttente(0);
        chronometre = new Timeline(new KeyFrame(Duration.seconds(1), evenement -> {
            secondesEcoulees++;
            vue.afficherAttente(secondesEcoulees);
        }));
        chronometre.setCycleCount(Timeline.INDEFINITE);
        chronometre.play();

        delaiMaximum = new PauseTransition(Duration.seconds(DELAI_MAXIMUM_SECONDES));
        delaiMaximum.setOnFinished(evenement -> annuler("La demande a dépassé " + (DELAI_MAXIMUM_SECONDES / 60)
                + " minutes et a été arrêtée. Essayez une question plus simple."));
        delaiMaximum.play();
    }

    private void arreterChronometres() {
        if (chronometre != null) {
            chronometre.stop();
            chronometre = null;
        }
        if (delaiMaximum != null) {
            delaiMaximum.stop();
            delaiMaximum = null;
        }
    }
}
