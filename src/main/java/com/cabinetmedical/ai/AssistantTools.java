// src/main/java/com/cabinetmedical/ai/AssistantTools.java
package com.cabinetmedical.ai;

import com.cabinetmedical.util.ValidationUtil;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Les cinq recherches que le modèle peut demander. Chaque appel est validé ici et
 * renvoie un résultat JSON ; aucune exception ne remonte et rien n'est modifié.
 */
public class AssistantTools {

    private static final Logger JOURNAL = Logger.getLogger(AssistantTools.class.getName());
    private static final int MAX_PATIENTS = 10;
    private static final int MAX_MEDECINS = 20;
    private static final int LIMITE_PAR_DEFAUT = 25;
    private static final int PAS_EN_MINUTES = 15;
    private static final int LONGUEUR_MAXIMALE_TEXTE = 60;

    private record Patient(String telephone, String nom, String prenom, String naissance) {
    }

    private record Medecin(String matricule, String nom, String prenom, String specialite) {
    }

    /** Arrête un outil avec un résultat déjà prêt (introuvable, ambigu). */
    private static final class Arret extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final transient JsonObject resultat;

        Arret(JsonObject resultat) {
            this.resultat = resultat;
        }
    }

    private final ReadOnlyDatabase base;
    private final Clock horloge;
    private final ZoneId fuseau;
    private final int maxLignes;

    public AssistantTools(ReadOnlyDatabase base, AssistantConfig config, Clock horloge) {
        this.base = base;
        this.fuseau = config.timezone();
        this.horloge = horloge.withZone(fuseau);
        this.maxLignes = config.maxRows();
    }

    public JsonObject executer(String outil, JsonObject arguments) {
        try {
            return switch (outil == null ? "" : outil) {
                case "find_patients" -> chercherPatients(arguments);
                case "find_doctors" -> chercherMedecins(arguments);
                case "list_appointments" -> listerRendezVous(arguments);
                case "check_slot" -> verifierCreneau(arguments);
                case "count_appointments" -> compterRendezVous(arguments);
                default -> message("INVALID_ARGUMENT", "Outil inconnu.");
            };
        } catch (Arret e) {
            return e.resultat;
        } catch (Arguments.Invalide e) {
            return message("INVALID_ARGUMENT", e.getMessage());
        } catch (SQLException e) {
            // Seul le code d'erreur est journalisé : jamais de donnée de patient.
            JOURNAL.warning("Lecture impossible (code SQLite " + e.getErrorCode() + ")");
            boolean occupee = (e.getErrorCode() & 0xff) == 5;
            return message("ERROR", occupee
                    ? "La base de données est occupée, réessayez."
                    : "La base de données n'a pas pu être lue.");
        }
    }

    // ---- Les outils ----

    private JsonObject chercherPatients(JsonObject json) throws SQLException {
        Arguments a = new Arguments(json, Set.of("name", "birth_year", "phone_last4"));
        a.obligatoire("name");
        List<Patient> trouves = filtrerPatients(a, "name");
        if (trouves.isEmpty()) {
            return message("NO_MATCH", "Aucun patient ne correspond.");
        }
        JsonArray lignes = new JsonArray();
        trouves.stream().limit(MAX_PATIENTS).forEach(p -> lignes.add(enJson(p)));
        String statut = trouves.size() > MAX_PATIENTS ? "TRUNCATED" : trouves.size() > 1 ? "AMBIGUOUS" : "OK";
        return resultat(statut, trouves.size(), trouves.size() > MAX_PATIENTS, lignes);
    }

    private JsonObject chercherMedecins(JsonObject json) throws SQLException {
        Arguments a = new Arguments(json, Set.of("query"));
        String recherche = a.texte("query");
        List<Medecin> trouves = recherche == null ? tousLesMedecins() : filtrerMedecins(recherche, true);
        if (trouves.isEmpty()) {
            return message("NO_MATCH", "Aucun médecin ne correspond.");
        }
        JsonArray lignes = new JsonArray();
        trouves.stream().limit(MAX_MEDECINS).forEach(m -> lignes.add(enJson(m)));
        boolean tronque = trouves.size() > MAX_MEDECINS;
        return resultat(tronque ? "TRUNCATED" : "OK", trouves.size(), tronque, lignes);
    }

    private JsonObject listerRendezVous(JsonObject json) throws SQLException {
        Arguments a = new Arguments(json, Set.of("patient_name", "birth_year", "phone_last4", "doctor",
                "period", "date_from", "date_to", "status", "order", "limit"));
        Periode periode = lirePeriode(a);
        String[] statuts = lireStatuts(a);
        String ordre = a.choix("order", "asc", "asc", "desc");
        Integer demande = a.entier("limit", 1, maxLignes);
        int limite = demande != null ? demande : Math.min(LIMITE_PAR_DEFAUT, maxLignes);
        Patient patient = patientFacultatif(a);
        Medecin medecin = medecinFacultatif(a);
        Object[] filtre = filtre(medecin, patient, statuts, periode);

        JsonObject parStatut = new JsonObject();
        int total = 0;
        for (Object[] ligne : base.lire(RequetesLecture.COMPTE_PAR_STATUT, 3,
                r -> new Object[] {r.getString(1), r.getInt(2)}, filtre)) {
            parStatut.addProperty((String) ligne[0], (Integer) ligne[1]);
            total += (Integer) ligne[1];
        }

        String requete = ordre.equals("desc")
                ? RequetesLecture.RENDEZ_VOUS_DECROISSANT : RequetesLecture.RENDEZ_VOUS_CROISSANT;
        JsonArray lignes = new JsonArray();
        base.lire(requete, limite, r -> {
            JsonObject ligne = new JsonObject();
            ligne.addProperty("date_heure", r.getString(1));
            ligne.addProperty("statut", r.getString(2));
            ligne.addProperty("medecin_matricule", nettoyer(r.getString(3)));
            ligne.addProperty("medecin", nettoyer(r.getString(4) + " " + r.getString(5)));
            ligne.addProperty("patient", nettoyer(r.getString(6) + " " + r.getString(7)));
            return ligne;
        }, avec(filtre, limite)).forEach(lignes::add);

        boolean tronque = total > lignes.size();
        JsonObject reponse = resultat(total == 0 ? "NO_MATCH" : tronque ? "TRUNCATED" : "OK",
                lignes.size(), tronque, lignes);
        reponse.addProperty("total_count", total);
        reponse.add("counts_by_status", parStatut);
        reponse.add("range", enJson(periode));
        if (total == 0) {
            reponse.addProperty("note", "Aucun rendez-vous ne correspond à ces critères.");
        }
        return reponse;
    }

    private JsonObject compterRendezVous(JsonObject json) throws SQLException {
        Arguments a = new Arguments(json,
                Set.of("group_by", "period", "date_from", "date_to", "doctor", "status"));
        String groupe = a.choix("group_by", "none", "none", "doctor", "status", "day");
        Periode periode = lirePeriode(a);
        String[] statuts = lireStatuts(a);
        Object[] filtre = filtre(medecinFacultatif(a), null, statuts, periode);

        List<JsonObject> parStatut = base.lire(RequetesLecture.COMPTE_PAR_STATUT, 3,
                r -> compte(r.getString(1), r.getInt(2)), filtre);
        int total = parStatut.stream().mapToInt(o -> o.get("count").getAsInt()).sum();

        // Une ligne de plus que le maximum permet de savoir si la liste est coupée.
        List<JsonObject> groupes = switch (groupe) {
            case "status" -> parStatut;
            case "doctor" -> base.lire(RequetesLecture.COMPTE_PAR_MEDECIN, maxLignes + 1,
                    r -> compte(nettoyer(r.getString(1) + " " + r.getString(2) + " (" + r.getString(3) + ")"),
                            r.getInt(4)),
                    avec(filtre, maxLignes + 1));
            case "day" -> base.lire(RequetesLecture.COMPTE_PAR_JOUR, maxLignes + 1,
                    r -> compte(r.getString(1), r.getInt(2)), avec(filtre, maxLignes + 1));
            default -> List.of();
        };

        boolean tronque = groupes.size() > maxLignes;
        JsonArray lignes = new JsonArray();
        groupes.stream().limit(maxLignes).forEach(lignes::add);
        JsonObject reponse = resultat(total == 0 ? "NO_MATCH" : tronque ? "TRUNCATED" : "OK",
                lignes.size(), tronque, lignes);
        reponse.addProperty("total_count", total);
        JsonObject comptesParStatut = new JsonObject();
        parStatut.forEach(o -> comptesParStatut.add(o.get("label").getAsString(), o.get("count")));
        reponse.add("counts_by_status", comptesParStatut);
        reponse.add("range", enJson(periode));
        return reponse;
    }

    private JsonObject verifierCreneau(JsonObject json) throws SQLException {
        Arguments a = new Arguments(json,
                Set.of("doctor", "patient_name", "birth_year", "phone_last4", "date", "time"));
        LocalDateTime maintenant = LocalDateTime.now(horloge);
        LocalDate date = Periode.lireDate(a.obligatoire("date"), maintenant.toLocalDate(), true);
        LocalTime heure;
        try {
            heure = LocalTime.parse(a.obligatoire("time"), DateTimeFormatter.ofPattern("H:mm"));
        } catch (DateTimeParseException e) {
            throw new Arguments.Invalide("Heure invalide : utilisez HH:mm.");
        }
        Medecin medecin = medecinFacultatif(a);
        Patient patient = patientFacultatif(a);
        if (medecin == null && patient == null) {
            throw new Arguments.Invalide("Indiquez un médecin, un patient, ou les deux.");
        }
        LocalDateTime creneau = LocalDateTime.of(date, heure);
        String texteCreneau = new Periode(creneau, null).borneDebut();

        JsonArray lignes = new JsonArray();
        boolean occupe = false;
        if (medecin != null) {
            occupe |= etat(lignes, "medecin", medecin.nom() + " " + medecin.prenom(),
                    RequetesLecture.CRENEAU_MEDECIN, medecin.matricule(), texteCreneau);
        }
        if (patient != null) {
            occupe |= etat(lignes, "patient", patient.nom() + " " + patient.prenom(),
                    RequetesLecture.CRENEAU_PATIENT, patient.telephone(), texteCreneau);
        }

        JsonArray raisons = new JsonArray();
        if (creneau.isBefore(maintenant)) {
            raisons.add("Ce créneau est dans le passé.");
        }
        if (heure.getMinute() % PAS_EN_MINUTES != 0) {
            raisons.add("Les rendez-vous se prennent par pas de 15 minutes.");
        }
        JsonObject reponse = resultat("OK", lignes.size(), false, lignes);
        reponse.addProperty("verdict", !raisons.isEmpty() ? "NOT_BOOKABLE" : occupe ? "OCCUPIED" : "AVAILABLE");
        reponse.add("reasons", raisons);
        reponse.addProperty("date_heure", texteCreneau);
        reponse.addProperty("timezone", fuseau.getId());
        return reponse;
    }

    /** Ajoute l'état d'une personne pour ce créneau ; renvoie true si elle est déjà prise. */
    private boolean etat(JsonArray lignes, String type, String nom, String requete,
                         String identifiant, String creneau) throws SQLException {
        // Pas de limite : plusieurs rendez-vous annulés peuvent précéder le rendez-vous actif.
        List<String> statuts = base.lire(requete, 0, r -> r.getString(1), identifiant, creneau);
        String actif = statuts.stream().filter(s -> !s.equals("ANNULE")).findFirst().orElse(null);
        JsonObject ligne = new JsonObject();
        ligne.addProperty("type", type);
        ligne.addProperty("nom", nettoyer(nom));
        ligne.addProperty("state", actif == null ? "FREE" : "OCCUPIED");
        if (actif != null) {
            ligne.addProperty("occupying_status", actif);
        }
        ligne.addProperty("cancelled_exists", statuts.contains("ANNULE"));
        lignes.add(ligne);
        return actif != null;
    }

    // ---- Identification des personnes : jamais le premier résultat au hasard ----

    private Patient patientFacultatif(Arguments a) throws SQLException {
        if (a.texte("patient_name") == null) {
            if (a.texte("birth_year") != null || a.texte("phone_last4") != null) {
                throw new Arguments.Invalide("patient_name est obligatoire avec birth_year ou phone_last4.");
            }
            return null;
        }
        List<Patient> trouves = filtrerPatients(a, "patient_name");
        if (trouves.isEmpty()) {
            throw new Arret(message("NO_MATCH", "Aucun patient ne correspond."));
        }
        if (trouves.size() > 1) {
            JsonArray lignes = new JsonArray();
            trouves.stream().limit(MAX_PATIENTS).forEach(p -> lignes.add(enJson(p)));
            JsonObject reponse = resultat("AMBIGUOUS", trouves.size(), trouves.size() > MAX_PATIENTS, lignes);
            reponse.addProperty("note", "Plusieurs patients correspondent : demander l'année de naissance "
                    + "ou les 4 derniers chiffres du téléphone.");
            throw new Arret(reponse);
        }
        return trouves.get(0);
    }

    private Medecin medecinFacultatif(Arguments a) throws SQLException {
        String recherche = a.texte("doctor");
        if (recherche == null) {
            return null;
        }
        List<Medecin> trouves = filtrerMedecins(recherche, false);
        if (trouves.isEmpty()) {
            throw new Arret(message("NO_MATCH", "Aucun médecin ne correspond."));
        }
        if (trouves.size() > 1) {
            JsonArray lignes = new JsonArray();
            trouves.stream().limit(MAX_MEDECINS).forEach(m -> lignes.add(enJson(m)));
            JsonObject reponse = resultat("AMBIGUOUS", trouves.size(), trouves.size() > MAX_MEDECINS, lignes);
            reponse.addProperty("note", "Plusieurs médecins correspondent : demander le matricule.");
            throw new Arret(reponse);
        }
        return trouves.get(0);
    }

    private List<Patient> filtrerPatients(Arguments a, String champNom) throws SQLException {
        String recherche = normaliserNom(a.texte(champNom));
        Integer annee = a.entier("birth_year", 1900, 2200);
        String fin = a.texte("phone_last4");
        if (fin != null && !fin.matches("\\d{4}")) {
            throw new Arguments.Invalide("phone_last4 doit contenir 4 chiffres.");
        }
        return base.lire(RequetesLecture.PATIENTS, 0,
                        r -> new Patient(r.getString(1), r.getString(2), r.getString(3), r.getString(4)))
                .stream()
                .filter(p -> contientNom(p.nom(), p.prenom(), recherche))
                .filter(p -> annee == null || p.naissance().startsWith(annee + "-"))
                .filter(p -> fin == null || p.telephone().endsWith(fin))
                .toList();
    }

    private List<Medecin> tousLesMedecins() throws SQLException {
        return base.lire(RequetesLecture.MEDECINS, 0,
                r -> new Medecin(r.getString(1), r.getString(2), r.getString(3), r.getString(4)));
    }

    private List<Medecin> filtrerMedecins(String texte, boolean avecSpecialite) throws SQLException {
        List<Medecin> tous = tousLesMedecins();
        String exact = ValidationUtil.normaliserPourRecherche(texte);
        // Un matricule exact désigne un seul médecin.
        List<Medecin> parMatricule = tous.stream()
                .filter(m -> ValidationUtil.normaliserPourRecherche(m.matricule()).equals(exact))
                .toList();
        if (!parMatricule.isEmpty()) {
            return parMatricule;
        }
        String recherche = normaliserNom(exact.replaceFirst("^(dr\\.?|docteur)\\s+", ""));
        Predicate<Medecin> condition = m -> contientNom(m.nom(), m.prenom(), recherche);
        if (avecSpecialite) {
            condition = condition
                    .or(m -> ValidationUtil.normaliserPourRecherche(m.specialite()).contains(recherche))
                    .or(m -> ValidationUtil.normaliserPourRecherche(m.matricule()).contains(recherche));
        }
        return tous.stream().filter(condition).toList();
    }

    private static String normaliserNom(String texte) {
        String recherche = ValidationUtil.normaliserPourRecherche(texte);
        if (recherche.length() < 2) {
            throw new Arguments.Invalide("Le nom recherché est trop court.");
        }
        return recherche;
    }

    private static boolean contientNom(String nom, String prenom, String recherche) {
        return ValidationUtil.normaliserPourRecherche(nom + " " + prenom).contains(recherche)
                || ValidationUtil.normaliserPourRecherche(prenom + " " + nom).contains(recherche);
    }

    // ---- Périodes, statuts et mise en forme ----

    private Periode lirePeriode(Arguments a) {
        LocalDateTime maintenant = LocalDateTime.now(horloge);
        String nom = a.choix("period", null, Periode.NOMS);
        String de = a.texte("date_from");
        String a2 = a.texte("date_to");
        if (nom != null) {
            if (de != null || a2 != null) {
                throw new Arguments.Invalide("Utilisez period OU date_from/date_to, pas les deux.");
            }
            return Periode.nommee(nom, maintenant);
        }
        LocalDate debut = de == null ? null : Periode.lireDate(de, maintenant.toLocalDate(), false);
        LocalDate fin = a2 == null ? null : Periode.lireDate(a2, maintenant.toLocalDate(), false);
        if (debut != null && fin != null && fin.isBefore(debut)) {
            throw new Arguments.Invalide("date_to est avant date_from.");
        }
        return Periode.jours(debut, fin == null ? null : fin.plusDays(1));
    }

    /** Toujours trois valeurs (répétées au besoin) pour que la requête reste constante. */
    private String[] lireStatuts(Arguments a) {
        boolean aVenir = "upcoming".equalsIgnoreCase(a.texte("period"));
        String statut = a.choix("status", "ACTIVE", "ACTIVE", "PLANIFIE", "EFFECTUE", "ANNULE", "ALL");
        if (aVenir) {
            if (!statut.equals("ACTIVE") && !statut.equals("PLANIFIE")) {
                throw new Arguments.Invalide("upcoming ne concerne que les rendez-vous planifiés.");
            }
            statut = "PLANIFIE";
        }
        return switch (statut) {
            case "ACTIVE" -> new String[] {"PLANIFIE", "EFFECTUE", "EFFECTUE"};
            case "ALL" -> new String[] {"PLANIFIE", "EFFECTUE", "ANNULE"};
            default -> new String[] {statut, statut, statut};
        };
    }

    private static Object[] filtre(Medecin medecin, Patient patient, String[] statuts, Periode periode) {
        String matricule = medecin == null ? null : medecin.matricule();
        String telephone = patient == null ? null : patient.telephone();
        return new Object[] {matricule, matricule, telephone, telephone,
            statuts[0], statuts[1], statuts[2], periode.borneDebut(), periode.borneFin()};
    }

    private static Object[] avec(Object[] parametres, Object dernier) {
        List<Object> liste = new ArrayList<>(java.util.Arrays.asList(parametres));
        liste.add(dernier);
        return liste.toArray();
    }

    private JsonObject enJson(Periode periode) {
        JsonObject json = new JsonObject();
        if (periode.debut() != null) {
            json.addProperty("from", periode.borneDebut());
        }
        if (periode.fin() != null) {
            json.addProperty("before", periode.borneFin());
        }
        json.addProperty("timezone", fuseau.getId());
        return json;
    }

    /** Le modèle ne reçoit que l'année de naissance et les 4 derniers chiffres. */
    private static JsonObject enJson(Patient p) {
        JsonObject json = new JsonObject();
        json.addProperty("nom", nettoyer(p.nom()));
        json.addProperty("prenom", nettoyer(p.prenom()));
        json.addProperty("annee_naissance", p.naissance().substring(0, Math.min(4, p.naissance().length())));
        json.addProperty("telephone_fin", p.telephone().substring(Math.max(0, p.telephone().length() - 4)));
        return json;
    }

    private static JsonObject enJson(Medecin m) {
        JsonObject json = new JsonObject();
        json.addProperty("matricule", nettoyer(m.matricule()));
        json.addProperty("nom", nettoyer(m.nom()));
        json.addProperty("prenom", nettoyer(m.prenom()));
        json.addProperty("specialite", nettoyer(m.specialite()));
        return json;
    }

    private static JsonObject compte(String libelle, int nombre) {
        JsonObject json = new JsonObject();
        json.addProperty("label", libelle);
        json.addProperty("count", nombre);
        return json;
    }

    /** Texte venant de la base ou du modèle : sans caractères de contrôle et borné. */
    static String nettoyer(String texte) {
        if (texte == null) {
            return "";
        }
        String propre = texte.replaceAll("[\\p{Cc}\\p{Cf}\\u2028\\u2029]+", " ");
        return propre.length() > LONGUEUR_MAXIMALE_TEXTE
                ? propre.substring(0, LONGUEUR_MAXIMALE_TEXTE) : propre;
    }

    private static JsonObject resultat(String statut, int nombre, boolean tronque, JsonArray lignes) {
        JsonObject json = new JsonObject();
        json.addProperty("status", statut);
        json.addProperty("count", nombre);
        json.addProperty("truncated", tronque);
        json.add("rows", lignes);
        return json;
    }

    private static JsonObject message(String statut, String note) {
        JsonObject json = resultat(statut, 0, false, new JsonArray());
        json.addProperty("note", note);
        return json;
    }

    // ---- Définitions envoyées au modèle (format Ollama, JSON Schema) ----

    /**
     * Les cinq outils tels que le modèle les voit. Les noms et les arguments doivent rester
     * identiques à ceux que {@link #executer} accepte (un test le vérifie).
     */
    public static JsonArray definitions() {
        String nomPatient = "Patient last name and/or first name, in any order.";
        String anneeNaissance = "Birth year, to tell apart patients with the same name.";
        String finTelephone = "Last 4 digits of the patient's phone number, to tell apart patients with the same name.";
        String medecin = "Doctor last name, first name (optionally prefixed by Dr) or matricule such as M1.";

        JsonArray outils = new JsonArray();

        JsonObject patients = new JsonObject();
        propriete(patients, "name", "string", nomPatient);
        propriete(patients, "birth_year", "integer", anneeNaissance);
        propriete(patients, "phone_last4", "string", finTelephone);
        outils.add(definition("find_patients",
                "Find patients by name. Returns up to 10 candidates with last name, first name, birth year and "
                + "last 4 phone digits. status AMBIGUOUS means several patients match: never pick one, ask for "
                + "birth_year or phone_last4.",
                patients, "name"));

        JsonObject medecins = new JsonObject();
        propriete(medecins, "query", "string",
                "Doctor name, matricule or speciality. Omit to list all doctors.");
        outils.add(definition("find_doctors",
                "Find doctors by name, matricule or speciality. Returns matricule, last name, first name and speciality.",
                medecins));

        JsonObject liste = new JsonObject();
        propriete(liste, "patient_name", "string", nomPatient);
        propriete(liste, "birth_year", "integer", anneeNaissance);
        propriete(liste, "phone_last4", "string", finTelephone);
        propriete(liste, "doctor", "string", medecin);
        proprietesPeriode(liste);
        proprieteStatut(liste);
        propriete(liste, "order", "string", "Sort by date: asc (default) or desc.", "asc", "desc");
        propriete(liste, "limit", "integer", "Maximum number of rows returned (default 25).");
        outils.add(definition("list_appointments",
                "List appointments with date and time, status, doctor and patient names. Filters can be combined. "
                + "Also returns total_count and counts_by_status for the whole filter, and the resolved range. "
                + "For one patient, give patient_name (plus birth_year or phone_last4 if ambiguous).",
                liste));

        JsonObject creneau = new JsonObject();
        propriete(creneau, "doctor", "string", medecin);
        propriete(creneau, "patient_name", "string", nomPatient);
        propriete(creneau, "birth_year", "integer", anneeNaissance);
        propriete(creneau, "phone_last4", "string", finTelephone);
        propriete(creneau, "date", "string",
                "Date as YYYY-MM-DD, or MM-DD without a year (next occurrence).");
        propriete(creneau, "time", "string", "Time as HH:mm, for example 10:00.");
        outils.add(definition("check_slot",
                "Check an exact date and time for a doctor, a patient or both (give doctor and/or patient_name). "
                + "verdict is AVAILABLE (no non-cancelled appointment at that exact time), OCCUPIED, or NOT_BOOKABLE "
                + "(past time, or minutes not a multiple of 15: see reasons). rows give the state of each person.",
                creneau, "date", "time"));

        JsonObject comptes = new JsonObject();
        propriete(comptes, "group_by", "string",
                "Group the counts: none (default, one total only), doctor (use it for 'which doctor' or 'per doctor' "
                + "questions), status, or day (use it for 'per day' questions).", "none", "doctor", "status", "day");
        proprietesPeriode(comptes);
        propriete(comptes, "doctor", "string", medecin);
        proprieteStatut(comptes);
        outils.add(definition("count_appointments",
                "Count appointments, optionally grouped by doctor, status or day. Returns aggregates only: "
                + "total_count (the number to report), counts_by_status, and one row {label, count} per group "
                + "(no rows when group_by is none).",
                comptes));
        return outils;
    }

    private static void proprietesPeriode(JsonObject proprietes) {
        propriete(proprietes, "period", "string",
                "Named period resolved by the application (week = Monday to Sunday; upcoming = from now on, "
                + "planned only). Use period OR date_from/date_to, never both.", Periode.NOMS);
        propriete(proprietes, "date_from", "string",
                "First day, as YYYY-MM-DD or MM-DD (current year).");
        propriete(proprietes, "date_to", "string",
                "Last day included, as YYYY-MM-DD or MM-DD (current year).");
    }

    private static void proprieteStatut(JsonObject proprietes) {
        propriete(proprietes, "status", "string",
                "ACTIVE (default) = planned and done, cancelled excluded; PLANIFIE; EFFECTUE; ANNULE; "
                + "ALL = everything including cancelled (use it for a full history).",
                "ACTIVE", "PLANIFIE", "EFFECTUE", "ANNULE", "ALL");
    }

    private static void propriete(JsonObject proprietes, String nom, String type, String description,
                                  String... valeursPermises) {
        JsonObject propriete = new JsonObject();
        propriete.addProperty("type", type);
        propriete.addProperty("description", description);
        if (valeursPermises.length > 0) {
            JsonArray valeurs = new JsonArray();
            for (String valeur : valeursPermises) {
                valeurs.add(valeur);
            }
            propriete.add("enum", valeurs);
        }
        proprietes.add(nom, propriete);
    }

    private static JsonObject definition(String nom, String description, JsonObject proprietes,
                                         String... obligatoires) {
        JsonObject parametres = new JsonObject();
        parametres.addProperty("type", "object");
        parametres.add("properties", proprietes);
        JsonArray requis = new JsonArray();
        for (String champ : obligatoires) {
            requis.add(champ);
        }
        parametres.add("required", requis);
        JsonObject fonction = new JsonObject();
        fonction.addProperty("name", nom);
        fonction.addProperty("description", description);
        fonction.add("parameters", parametres);
        JsonObject outil = new JsonObject();
        outil.addProperty("type", "function");
        outil.add("function", fonction);
        return outil;
    }
}
