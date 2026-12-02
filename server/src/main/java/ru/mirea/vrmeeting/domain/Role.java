package ru.mirea.vrmeeting.domain;

/**
 * Роль участника в конкретном совещании. Права роли описаны здесь, а не
 * разбросаны проверками по коду обработки событий.
 */
public enum Role {
    ORGANIZER("организатор"),
    SECRETARY("секретарь"),
    PARTICIPANT("участник");

    private final String title;

    Role(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }

    public boolean canGiveFloor() {
        return this == ORGANIZER;
    }

    public boolean canEndMeeting() {
        return this == ORGANIZER;
    }

    public boolean canApproveProtocol() {
        return this == ORGANIZER;
    }

    /** Решения фиксирует секретарь, а если он не назначен или не подключён — организатор. */
    public boolean canRecordDecisions(boolean secretaryOnline) {
        return this == SECRETARY || (this == ORGANIZER && !secretaryOnline);
    }

    /** Обозначение роли в журнале совещания. */
    public String code() {
        return switch (this) {
            case ORGANIZER -> "organizer";
            case SECRETARY -> "secretary";
            case PARTICIPANT -> "participant";
        };
    }

    public static Role fromCode(String code) {
        return switch (code) {
            case "organizer" -> ORGANIZER;
            case "secretary" -> SECRETARY;
            default -> PARTICIPANT;
        };
    }
}
