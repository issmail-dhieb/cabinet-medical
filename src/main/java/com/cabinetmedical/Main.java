// src/main/java/com/cabinetmedical/Main.java
package com.cabinetmedical;

import com.cabinetmedical.ai.AssistantConfig;
import com.cabinetmedical.ai.AssistantService;
import com.cabinetmedical.ai.AssistantTools;
import com.cabinetmedical.ai.OllamaClient;
import com.cabinetmedical.ai.ReadOnlyDatabase;
import com.cabinetmedical.controller.AssistantController;
import com.cabinetmedical.controller.LoginController;
import com.cabinetmedical.controller.MainController;
import com.cabinetmedical.dao.MedecinDAO;
import com.cabinetmedical.dao.PatientDAO;
import com.cabinetmedical.dao.RendezVousDAO;
import com.cabinetmedical.dao.UtilisateurDAO;
import com.cabinetmedical.database.DatabaseConnection;
import com.cabinetmedical.database.DatabaseInitializer;
import com.cabinetmedical.service.AuthService;
import com.cabinetmedical.service.MedecinService;
import com.cabinetmedical.service.PatientService;
import com.cabinetmedical.service.RendezVousService;
import com.cabinetmedical.util.AlertUtil;
import com.cabinetmedical.view.AssistantView;
import com.cabinetmedical.view.LoginView;
import com.cabinetmedical.view.MainView;
import java.net.URL;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;

/**
 * Point d'entrée de l'application.
 * Initialise la base de données, crée les DAO et les services (une seule instance de chacun,
 * dont l'unique AuthService partagé), puis affiche l'écran de connexion
 * (ou de création du compte au premier lancement). La fenêtre principale s'ouvre après connexion.
 */
public class Main extends Application {

    private static final Logger LOGGER = Logger.getLogger(Main.class.getName());
    private static final String FEUILLE_DE_STYLE = "/css/style.css";
    private static final String FICHIER_REGLAGES_ASSISTANT = "assistant.properties";

    // Les deux contrôleurs s'appellent l'un l'autre (connexion -> fenêtre principale -> déconnexion).
    private LoginController controleurConnexion;
    private MainController controleurPrincipal;

    @Override
    public void start(Stage stage) {
        DatabaseConnection connexion = new DatabaseConnection();
        if (!initialiserBaseDeDonnees(connexion)) {
            Platform.exit();
            return;
        }

        MedecinDAO medecinDAO = new MedecinDAO(connexion);
        PatientDAO patientDAO = new PatientDAO(connexion);
        RendezVousDAO rendezVousDAO = new RendezVousDAO(connexion);
        AuthService authService = new AuthService(new UtilisateurDAO(connexion));

        LoginView vueConnexion = new LoginView();
        Scene scene = new Scene(vueConnexion.getRacine(), 1000, 650);
        ajouterFeuilleDeStyle(scene);

        controleurPrincipal = new MainController(
                authService,
                new MedecinService(medecinDAO),
                new PatientService(patientDAO),
                new RendezVousService(rendezVousDAO, medecinDAO, patientDAO),
                scene,
                new MainView(),
                () -> controleurConnexion.afficherApresDeconnexion());
        brancherAssistant(connexion, controleurPrincipal);
        controleurConnexion = new LoginController(
                authService, scene, vueConnexion, () -> controleurPrincipal.ouvrir());

        if (!controleurConnexion.demarrer()) {
            Platform.exit();
            return;
        }

        stage.setTitle("Cabinet médical");
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.setScene(scene);
        stage.show();
    }

    /**
     * Crée la section Assistant. Si les réglages sont invalides, l'application démarre quand même :
     * seule la section Assistant est désactivée et explique pourquoi.
     */
    private void brancherAssistant(DatabaseConnection connexion, MainController principal) {
        AssistantView vueAssistant = new AssistantView();
        AssistantController controleurAssistant;
        try {
            AssistantConfig config = AssistantConfig.charger(Path.of(FICHIER_REGLAGES_ASSISTANT));
            if (!ZoneId.systemDefault().equals(config.timezone())) {
                LOGGER.log(Level.WARNING, "Le fuseau du système ({0}) diffère de celui de l'assistant ({1}).",
                        new Object[] {ZoneId.systemDefault(), config.timezone()});
            }
            ReadOnlyDatabase base = new ReadOnlyDatabase(connexion.getFichier(), config.queryTimeout());
            AssistantTools outils = new AssistantTools(base, config, Clock.systemUTC());
            OllamaClient ollama = new OllamaClient(config);
            AssistantService service = new AssistantService(ollama::discuter, outils::executer, config,
                    Clock.systemUTC());
            controleurAssistant = new AssistantController(vueAssistant, service, config.model());
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Assistant indisponible", e);
            controleurAssistant = new AssistantController(vueAssistant,
                    "L'assistant est indisponible : " + e.getMessage());
        }
        principal.brancherAssistant(vueAssistant, controleurAssistant);
    }

    private boolean initialiserBaseDeDonnees(DatabaseConnection connexion) {
        try {
            new DatabaseInitializer(connexion).initialiser();
            return true;
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Impossible d'initialiser la base de données", e);
            AlertUtil.afficherErreur("Base de données indisponible",
                    "La base de données n'a pas pu être ouverte.\nFichier : " + connexion.getFichier());
            return false;
        }
    }

    private void ajouterFeuilleDeStyle(Scene scene) {
        URL feuille = Main.class.getResource(FEUILLE_DE_STYLE);
        if (feuille == null) {
            LOGGER.log(Level.WARNING, "Feuille de style introuvable : {0}", FEUILLE_DE_STYLE);
        } else {
            scene.getStylesheets().add(feuille.toExternalForm());
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}