package ru.mirea.vrmeeting.domain;

/** Присутствие участника на совещании (строка протокола). */
public record AttendanceRecord(Participation participation, long minutes, Status status) {

    public enum Status {
        PRESENT("присутствовал(а)"),
        PARTIAL("присутствовал(а) частично"),
        ABSENT("отсутствовал(а)");

        private final String title;

        Status(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }
}
