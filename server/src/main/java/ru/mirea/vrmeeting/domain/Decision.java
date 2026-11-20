package ru.mirea.vrmeeting.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;

/**
 * Решение по пункту повестки (сущность «Решение»). Ссылки на пункт и ответственного
 * хранятся так, как их ввёл секретарь; их корректность проверяют правила протокола.
 */
public class Decision {
    private final int agendaItemId;
    private final String text;
    private final long responsibleUserId;
    private final String deadlineText;
    private final LocalDate deadline;
    private final Participation recordedBy;
    private final LocalTime recordedAt;

    public Decision(int agendaItemId, String text, long responsibleUserId, String deadlineText,
                    Participation recordedBy, LocalTime recordedAt) {
        this.agendaItemId = agendaItemId;
        this.text = text;
        this.responsibleUserId = responsibleUserId;
        this.deadlineText = deadlineText;
        this.deadline = parseDate(deadlineText);
        this.recordedBy = recordedBy;
        this.recordedAt = recordedAt;
    }

    private static LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException | NullPointerException e) {
            return null;   // срок не указан или указан неверно — это выявит проверка протокола
        }
    }

    public int agendaItemId() { return agendaItemId; }
    public String text() { return text; }
    public long responsibleUserId() { return responsibleUserId; }
    public String deadlineText() { return deadlineText; }
    public LocalDate deadline() { return deadline; }
    public Participation recordedBy() { return recordedBy; }
    public LocalTime recordedAt() { return recordedAt; }
}
