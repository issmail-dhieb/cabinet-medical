// src/main/java/com/cabinetmedical/ai/RequetesLecture.java
package com.cabinetmedical.ai;

/**
 * Toutes les requêtes que l'assistant peut exécuter. Elles sont constantes : aucune
 * valeur n'est jamais ajoutée au texte SQL, et la table des comptes n'y figure pas.
 */
final class RequetesLecture {

    static final String PATIENTS =
            "SELECT numero_telephone, nom, prenom, date_naissance FROM patients ORDER BY nom, prenom";

    static final String MEDECINS =
            "SELECT matricule, nom, prenom, specialite FROM medecins ORDER BY nom, prenom";

    // Filtre commun : médecin et patient facultatifs, trois statuts, période [début, fin[.
    private static final String FILTRE =
            " WHERE (? IS NULL OR r.matricule_medecin = ?)"
            + " AND (? IS NULL OR r.numero_telephone_patient = ?)"
            + " AND r.statut IN (?, ?, ?)"
            + " AND r.date_heure >= ? AND r.date_heure < ?";

    private static final String DETAIL =
            "SELECT r.date_heure, r.statut, m.matricule, m.nom, m.prenom, p.nom, p.prenom"
            + " FROM rendez_vous r"
            + " JOIN medecins m ON m.matricule = r.matricule_medecin"
            + " JOIN patients p ON p.numero_telephone = r.numero_telephone_patient";

    static final String RENDEZ_VOUS_CROISSANT =
            DETAIL + FILTRE + " ORDER BY r.date_heure ASC, r.id ASC LIMIT ?";

    static final String RENDEZ_VOUS_DECROISSANT =
            DETAIL + FILTRE + " ORDER BY r.date_heure DESC, r.id DESC LIMIT ?";

    static final String COMPTE_PAR_STATUT =
            "SELECT r.statut, COUNT(*) FROM rendez_vous r" + FILTRE + " GROUP BY r.statut ORDER BY r.statut";

    static final String COMPTE_PAR_MEDECIN =
            "SELECT m.nom, m.prenom, m.matricule, COUNT(*) FROM rendez_vous r"
            + " JOIN medecins m ON m.matricule = r.matricule_medecin" + FILTRE
            + " GROUP BY m.matricule ORDER BY COUNT(*) DESC, m.nom, m.prenom LIMIT ?";

    static final String COMPTE_PAR_JOUR =
            "SELECT substr(r.date_heure, 1, 10), COUNT(*) FROM rendez_vous r" + FILTRE
            + " GROUP BY substr(r.date_heure, 1, 10) ORDER BY 1 LIMIT ?";

    static final String CRENEAU_MEDECIN =
            "SELECT statut FROM rendez_vous WHERE matricule_medecin = ? AND date_heure = ?";

    static final String CRENEAU_PATIENT =
            "SELECT statut FROM rendez_vous WHERE numero_telephone_patient = ? AND date_heure = ?";

    private RequetesLecture() {
    }
}
