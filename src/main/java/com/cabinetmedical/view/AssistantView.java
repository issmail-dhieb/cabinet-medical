// src/main/java/com/cabinetmedical/view/AssistantView.java
package com.cabinetmedical.view;

import com.cabinetmedical.ai.AssistantResult;
import com.cabinetmedical.model.StatutRendezVous;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Section « Assistant » : question en français, réponse, et les données réelles lues dans la base
 * (pour que l'utilisateur puisse vérifier la réponse). Lecture seule : aucun bouton ne crée, ne modifie
 * ni n'annule quoi que ce soit. Cette classe construit uniquement l'interface ; AssistantController
 * lance la demande et fournit les résultats.
 */
public class AssistantView {

    private static final String[] EXEMPLES = {
        "Quels sont les rendez-vous de demain ?",
        "Quel médecin a le plus de rendez-vous ce mois-ci ?",
        "Combien de rendez-vous sont annulés cette semaine ?"
    };
    private static final String STYLE_ERREUR = "message-erreur";
    private static final String STYLE_INFO = "message-info";
    private static final String STYLE_AVERTISSEMENT = "message-avertissement";
    private static final int LIGNES_MAXIMUM_VISIBLES = 8;
    private static final double HAUTEUR_LIGNE_TABLEAU = 34;

    private final VBox racine = new VBox(16);
    private final TextField champQuestion = new TextField();
    private final Button boutonDemander = new Button("Demander");
    private final Button boutonAnnuler = new Button("Annuler la demande");
    private final Button[] boutonsExemples = new Button[EXEMPLES.length];
    private final Label aide = new Label();
    private final Label statut = new Label();
    private final Label message = new Label();
    private final VBox carteReponse = new VBox(12);
    private final Label texteReponse = new Label();
    private final VBox zoneAvis = new VBox(4);
    private final VBox zoneDonnees = new VBox(12);

    public AssistantView() {
        statut.getStyleClass().add("texte-aide");
        statut.setWrapText(true);
        statut.setMinHeight(Region.USE_PREF_SIZE);
        racine.getChildren().addAll(construireQuestion(), statut, message, construireReponse());
        effacerStatut();
        effacerMessage();
        effacerResultat();
    }

    // ---------- Accès aux éléments ----------

    public Parent getRacine() {
        return racine;
    }

    public String getQuestion() {
        return champQuestion.getText();
    }

    public Button getBoutonDemander() {
        return boutonDemander;
    }

    public Button getBoutonAnnuler() {
        return boutonAnnuler;
    }

    /** Appelé quand l'utilisateur appuie sur Entrée dans le champ de la question. */
    public void setOnValidation(Runnable action) {
        champQuestion.setOnAction(evenement -> action.run());
    }

    // ---------- États de l'écran ----------

    /** Écran au repos : champ vide, aucun résultat. */
    public void reinitialiser(String nomModele) {
        champQuestion.clear();
        effacerResultat();
        effacerMessage();
        finAttente();
        aide.setText("Modèle local : " + nomModele + ". Aucune donnée ne quitte cet ordinateur. "
                + "L'assistant lit la base ; il ne peut ni créer, ni modifier, ni annuler un rendez-vous.");
    }

    /** L'assistant ne peut pas démarrer (réglages invalides) : on le dit et on bloque la saisie. */
    public void afficherIndisponible(String raison) {
        champQuestion.clear();
        effacerResultat();
        effacerStatut();
        afficherErreur(raison);
        aide.setText("L'assistant est désactivé tant que le fichier assistant.properties n'est pas corrigé.");
        champQuestion.setDisable(true);
        boutonDemander.setDisable(true);
        for (Button exemple : boutonsExemples) {
            exemple.setDisable(true);
        }
        boutonAnnuler.setVisible(false);
        boutonAnnuler.setManaged(false);
    }

    /** Une demande est en cours : saisie bloquée, bouton d'annulation visible, durée écoulée affichée. */
    public void afficherAttente(long secondes) {
        champQuestion.setDisable(true);
        boutonDemander.setDisable(true);
        for (Button exemple : boutonsExemples) {
            exemple.setDisable(true);
        }
        boutonAnnuler.setVisible(true);
        boutonAnnuler.setManaged(true);
        statut.setText("Demande en cours… " + secondes + " s. Le premier appel peut prendre environ une minute "
                + "(chargement du modèle).");
        statut.setVisible(true);
        statut.setManaged(true);
    }

    /** La demande est terminée (réponse, erreur ou annulation) : la saisie est de nouveau possible. */
    public void finAttente() {
        champQuestion.setDisable(false);
        boutonDemander.setDisable(false);
        for (Button exemple : boutonsExemples) {
            exemple.setDisable(false);
        }
        boutonAnnuler.setVisible(false);
        boutonAnnuler.setManaged(false);
        effacerStatut();
    }

    public void focuserQuestion() {
        champQuestion.requestFocus();
    }

    // ---------- Résultats et messages ----------

    public void effacerResultat() {
        carteReponse.setVisible(false);
        carteReponse.setManaged(false);
        texteReponse.setText("");
        zoneAvis.getChildren().clear();
        zoneDonnees.getChildren().clear();
    }

    /** Affiche la réponse, les avis (source, période, fuseau) et les données réellement lues. */
    public void afficherReponse(AssistantResult resultat) {
        effacerMessage();
        String reponse = resultat.reponse() == null ? "" : resultat.reponse().strip();
        texteReponse.setText(reponse.isEmpty() ? "Le modèle n'a pas donné de réponse." : reponse);

        zoneAvis.getChildren().clear();
        List<String> avis = AssistantPresentation.avis(resultat);
        for (int i = 0; i < avis.size(); i++) {
            Label ligne = creerTexte(avis.get(i), "texte-aide");
            if (i == 0 && resultat.aucuneRequete()) {
                ligne.getStyleClass().addAll("message", STYLE_AVERTISSEMENT);
            }
            zoneAvis.getChildren().add(ligne);
        }

        zoneDonnees.getChildren().clear();
        if (!resultat.aucuneRequete()) {
            zoneDonnees.getChildren().add(creerTexte("Données lues dans la base", "titre-section"));
            for (AssistantResult.ResultatOutil outil : resultat.resultats()) {
                zoneDonnees.getChildren().add(construireBlocOutil(outil));
            }
        }
        carteReponse.setVisible(true);
        carteReponse.setManaged(true);
    }

    public void afficherErreur(String texte) {
        afficherMessage(texte, STYLE_ERREUR);
    }

    public void afficherInfo(String texte) {
        afficherMessage(texte, STYLE_INFO);
    }

    public void effacerMessage() {
        message.setText("");
        message.setVisible(false);
        message.setManaged(false);
    }

    private void afficherMessage(String texte, String classeStyle) {
        message.getStyleClass().removeAll(STYLE_ERREUR, STYLE_INFO);
        message.getStyleClass().add(classeStyle);
        message.setText(texte);
        message.setVisible(true);
        message.setManaged(true);
    }

    private void effacerStatut() {
        statut.setText("");
        statut.setVisible(false);
        statut.setManaged(false);
    }

    // ---------- Construction ----------

    private VBox construireQuestion() {
        Label titre = new Label("Votre question");
        titre.getStyleClass().add("titre-section");

        champQuestion.getStyleClass().add("champ-recherche");
        champQuestion.setPromptText("Par exemple : le docteur Martin est-il disponible lundi à 10h ?");
        champQuestion.setMaxWidth(Double.MAX_VALUE);
        boutonDemander.getStyleClass().add("bouton-principal");
        boutonDemander.setMinWidth(Region.USE_PREF_SIZE);
        boutonAnnuler.setMinWidth(Region.USE_PREF_SIZE);
        boutonAnnuler.setVisible(false);
        boutonAnnuler.setManaged(false);

        HBox.setHgrow(champQuestion, Priority.ALWAYS);
        HBox saisie = new HBox(12, champQuestion, boutonDemander, boutonAnnuler);
        saisie.setAlignment(Pos.CENTER_LEFT);

        Label exemples = new Label("ESSAYER");
        exemples.getStyleClass().add("etiquette-champ");
        exemples.setMinWidth(Region.USE_PREF_SIZE);
        HBox ligneExemples = new HBox(8, exemples);
        ligneExemples.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < EXEMPLES.length; i++) {
            String question = EXEMPLES[i];
            Button exemple = new Button(question);
            exemple.getStyleClass().add("bouton-exemple");
            exemple.setOnAction(evenement -> {
                champQuestion.setText(question);
                champQuestion.requestFocus();
                champQuestion.positionCaret(question.length());
            });
            boutonsExemples[i] = exemple;
            ligneExemples.getChildren().add(exemple);
        }

        aide.getStyleClass().add("texte-aide");
        aide.setWrapText(true);
        aide.setMinHeight(Region.USE_PREF_SIZE);

        VBox carte = new VBox(12, titre, saisie, ligneExemples, aide);
        carte.getStyleClass().add("carte");
        carte.setPadding(new Insets(20));
        return carte;
    }

    private VBox construireReponse() {
        Label titre = new Label("Réponse");
        titre.getStyleClass().add("titre-section");
        texteReponse.getStyleClass().add("texte-reponse");
        texteReponse.setWrapText(true);
        texteReponse.setMinHeight(Region.USE_PREF_SIZE);
        texteReponse.setMaxWidth(Double.MAX_VALUE);

        carteReponse.getChildren().addAll(titre, texteReponse, zoneAvis, zoneDonnees);
        carteReponse.getStyleClass().add("carte");
        carteReponse.setPadding(new Insets(20));
        return carteReponse;
    }

    private VBox construireBlocOutil(AssistantResult.ResultatOutil outil) {
        VBox bloc = new VBox(6, creerTexte(AssistantPresentation.titreOutil(outil.outil()), "etiquette-champ"));
        for (String ligne : AssistantPresentation.resume(outil)) {
            bloc.getChildren().add(creerTexte(ligne, "texte-aide"));
        }
        JsonElement lignes = outil.resultat().get("rows");
        if (lignes != null && lignes.isJsonArray() && !lignes.getAsJsonArray().isEmpty()) {
            bloc.getChildren().add(creerTableau(lignes.getAsJsonArray()));
        }
        return bloc;
    }

    /** Tableau générique : une colonne par champ renvoyé par la base. */
    private TableView<JsonObject> creerTableau(JsonArray lignes) {
        TableView<JsonObject> tableau = new TableView<>();
        for (JsonElement ligne : lignes) {
            if (ligne.isJsonObject()) {
                tableau.getItems().add(ligne.getAsJsonObject());
            }
        }
        for (String cle : AssistantPresentation.cles(lignes)) {
            tableau.getColumns().add(creerColonne(cle));
        }
        tableau.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tableau.setFixedCellSize(HAUTEUR_LIGNE_TABLEAU);
        double hauteur = (Math.min(tableau.getItems().size(), LIGNES_MAXIMUM_VISIBLES) + 1) * HAUTEUR_LIGNE_TABLEAU + 6;
        tableau.setPrefHeight(hauteur);
        tableau.setMinHeight(hauteur);
        tableau.setMaxHeight(hauteur);
        return tableau;
    }

    private TableColumn<JsonObject, String> creerColonne(String cle) {
        TableColumn<JsonObject, String> colonne = new TableColumn<>(AssistantPresentation.enteteColonne(cle));
        colonne.setSortable(false);
        colonne.setReorderable(false);
        if (AssistantPresentation.estCleStatut(cle)) {
            // Le code du statut sert à choisir le badge ; le libellé français est toujours affiché.
            colonne.setCellValueFactory(cellule -> new ReadOnlyStringWrapper(
                    AssistantPresentation.valeur("code", cellule.getValue().get(cle))));
            colonne.setCellFactory(c -> new CelluleStatut());
        } else {
            colonne.setCellValueFactory(cellule -> new ReadOnlyStringWrapper(
                    AssistantPresentation.valeur(cle, cellule.getValue().get(cle))));
        }
        return colonne;
    }

    /** Cellule d'un statut de rendez-vous : même badge que la section Rendez-vous. */
    private static final class CelluleStatut extends TableCell<JsonObject, String> {
        @Override
        protected void updateItem(String code, boolean vide) {
            super.updateItem(code, vide);
            setText(null);
            if (vide || code == null || code.isEmpty()) {
                setGraphic(null);
                return;
            }
            try {
                StatutRendezVous statut = StatutRendezVous.depuisCode(code);
                Label badge = new Label(statut.getLibelle());
                badge.getStyleClass().addAll("badge-statut", "badge-" + statut.name().toLowerCase(java.util.Locale.ROOT));
                setGraphic(badge);
            } catch (IllegalArgumentException e) {
                setGraphic(null);
                setText(code);
            }
        }
    }

    private static Label creerTexte(String texte, String classeStyle) {
        Label label = new Label(texte);
        label.getStyleClass().add(classeStyle);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
