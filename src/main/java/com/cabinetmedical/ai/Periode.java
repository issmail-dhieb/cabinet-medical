// src/main/java/com/cabinetmedical/ai/Periode.java
package com.cabinetmedical.ai;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;

/**
 * Intervalle [début, fin[ ; une borne null signifie « sans limite ».
 * Les dates relatives sont calculées ici et jamais par le modèle.
 */
record Periode(LocalDateTime debut, LocalDateTime fin) {

    static final String[] NOMS = {"yesterday", "today", "tomorrow", "last_week", "this_week",
        "next_week", "last_month", "this_month", "next_month", "upcoming"};

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    static Periode nommee(String nom, LocalDateTime maintenant) {
        LocalDate jour = maintenant.toLocalDate();
        LocalDate lundi = jour.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate premier = jour.withDayOfMonth(1);
        return switch (nom) {
            case "yesterday" -> jours(jour.minusDays(1), jour);
            case "today" -> jours(jour, jour.plusDays(1));
            case "tomorrow" -> jours(jour.plusDays(1), jour.plusDays(2));
            case "last_week" -> jours(lundi.minusWeeks(1), lundi);
            case "this_week" -> jours(lundi, lundi.plusWeeks(1));
            case "next_week" -> jours(lundi.plusWeeks(1), lundi.plusWeeks(2));
            case "last_month" -> jours(premier.minusMonths(1), premier);
            case "this_month" -> jours(premier, premier.plusMonths(1));
            case "next_month" -> jours(premier.plusMonths(1), premier.plusMonths(2));
            case "upcoming" -> new Periode(maintenant, null);
            default -> throw new Arguments.Invalide("Période inconnue.");
        };
    }

    static Periode jours(LocalDate debut, LocalDate finExclue) {
        return new Periode(debut == null ? null : debut.atStartOfDay(),
                finExclue == null ? null : finExclue.atStartOfDay());
    }

    /**
     * Lit AAAA-MM-JJ ou MM-JJ. Sans année : l'année en cours, ou, si
     * {@code prochaine} est vrai, la prochaine occurrence à partir d'aujourd'hui.
     */
    static LocalDate lireDate(String texte, LocalDate aujourdhui, boolean prochaine) {
        try {
            if (!texte.matches("\\d{2}-\\d{2}")) {
                return LocalDate.parse(texte);
            }
            MonthDay jourMois = MonthDay.parse("--" + texte);
            int annee = aujourdhui.getYear();
            if (prochaine) {
                while (!jourMois.isValidYear(annee) || jourMois.atYear(annee).isBefore(aujourdhui)) {
                    annee++;
                }
            } else if (!jourMois.isValidYear(annee)) {
                throw new Arguments.Invalide("Cette date n'existe pas cette année.");
            }
            return jourMois.atYear(annee);
        } catch (DateTimeException e) {
            throw new Arguments.Invalide("Date invalide : utilisez AAAA-MM-JJ ou MM-JJ.");
        }
    }

    String borneDebut() {
        return debut == null ? "0000" : debut.format(FORMAT);
    }

    String borneFin() {
        return fin == null ? "9999" : fin.format(FORMAT);
    }
}
