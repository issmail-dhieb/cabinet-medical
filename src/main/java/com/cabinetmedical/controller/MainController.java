// src/main/java/com/cabinetmedical/controller/MainController.java
package com.cabinetmedical.controller;

import com.cabinetmedical.model.RendezVousDetail;
import com.cabinetmedical.model.Utilisateur;
import com.cabinetmedical.service.AuthService;
import com.cabinetmedical.service.MedecinService;
import com.cabinetmedical.service.PatientService;
import com.cabinetmedical.service.RendezVousService;
import com.cabinetmedical.service.ServiceException;
import com.cabinetmedical.view.MainView;
import com.cabinetmedical.view.MainView.Section;
import com.cabinetmedical.view.AssistantView;
import com.cabinetmedical.view.MedecinView;
import com.cabinetmedical.view.PatientView;
import com.cabinetmedical.view.RendezVousView;
import java.util.List;
import java.util.Optional;
import javafx.scene.Scene;

/**
 * Relie la fenêtre principale aux services : navigation entre les sections,
 * chiffres du tableau de bord et déconnexion. Aucune règle métier ni SQL ici.
 * La fenêtre ne s'ouvre que si AuthService indique qu'un utilisateur est connecté.
 */
public class MainController {

    private static final int PROCHAINS_RENDEZ_VOUS_AFFICHES = 5;

    private final AuthService authService;
    private final MedecinService medecinService;
    private final PatientService patientService;
    private final RendezVousService rendezVousService;
    private final Scene scene;
    private final MainView vue;
    private final Runnable apresDeconnexion;
    private final MedecinView vueMedecins;
    private final MedecinController controleurMedecins;
    private final PatientView vuePatients;
    private final PatientController controleurPatients;
    private final RendezVousView vueRendezVous;
    private final RendezVousController controleurRendezVous;
    private AssistantView vueAssistant;
    private AssistantController controleurAssistant;

    public MainController(AuthService authService, MedecinService medecinService,
                          PatientService patientService, RendezVousService rendezVousService,
                          Scene scene, MainView vue, Runnable apresDeconnexion) {
        this.authService = authService;
        this.medecinService = medecinService;
        this.patientService = patientService;
        this.rendezVousService = rendezVousService;
        this.scene = scene;
        this.vue = vue;
        this.apresDeconnexion = apresDeconnexion;
        this.vueMedecins = new MedecinView();
        this.controleurMedecins = new MedecinController(medecinService, vueMedecins);
        this.vuePatients = new PatientView();
        this.controleurPatients = new PatientController(patientService, vuePatients);
        this.vueRendezVous = new RendezVousView();
        this.controleurRendezVous = new RendezVousController(
                rendezVousService, medecinService, patientService, vueRendezVous);
        brancherActions();
    }

    /** Ouvre la fenêtre principale sur le tableau de bord. Sans utilisateur connecté, retourne à la connexion. */
    public void ouvrir() {
        Optional<Utilisateur> connecte = authService.getUtilisateurConnecte();
        if (connecte.isEmpty()) {
            apresDeconnexion.run();
            return;
        }
        vue.definirUtilisateur(connecte.get().getNomUtilisateur());
        afficherSection(Section.TABLEAU_DE_BORD);
        scene.setRoot(vue.getRacine());
    }

    /** Branche la section Assistant (créée dans Main). Sans cet appel, la section affiche un message d'indisponibilité. */
    public void brancherAssistant(AssistantView vue, AssistantController controleur) {
        this.vueAssistant = vue;
        this.controleurAssistant = controleur;
    }

    private void afficherAssistant() {
        if (controleurAssistant == null) {
            vue.afficherSectionEnPreparation(Section.ASSISTANT);
            return;
        }
        controleurAssistant.ouvrir();
        vue.afficherContenu(vueAssistant.getRacine());
    }

    private void brancherActions() {
        for (Section section : Section.values()) {
            vue.getBoutonNavigation(section).setOnAction(evenement -> afficherSection(section));
        }
        vue.getBoutonDeconnexion().setOnAction(evenement -> seDeconnecter());
    }

    private void afficherSection(Section section) {
        vue.marquerSectionActive(section);
        switch (section) {
            case TABLEAU_DE_BORD -> chargerTableauDeBord();
            case MEDECINS -> {
                controleurMedecins.ouvrir();
                vue.afficherContenu(vueMedecins.getRacine());
            }
            case PATIENTS -> {
                controleurPatients.ouvrir();
                vue.afficherContenu(vuePatients.getRacine());
            }
            case ASSISTANT -> afficherAssistant();
            case RENDEZ_VOUS -> {
                controleurRendezVous.ouvrir();
                vue.afficherContenu(vueRendezVous.getRacine());
            }
        }
    }

    private void chargerTableauDeBord() {
        try {
            int nombreMedecins = medecinService.listerTous().size();
            int nombrePatients = patientService.listerTous().size();
            List<RendezVousDetail> aVenir = rendezVousService.listerAVenir();
            int limite = Math.min(PROCHAINS_RENDEZ_VOUS_AFFICHES, aVenir.size());
            vue.afficherTableauDeBord(nombreMedecins, nombrePatients, aVenir.size(), aVenir.subList(0, limite));
        } catch (ServiceException e) {
            vue.afficherErreur​TableauDeBord(e.getMessage());
        }
    }

    private void seDeconnecter() {
        if (controleurAssistant != null) {
            controleurAssistant.fermer();
        }
        authService.deconnecter();
        apresDeconnexion.run();
    }
}