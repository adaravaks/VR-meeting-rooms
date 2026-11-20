package ru.mirea.vrmeeting.domain;

/** Замечание к протоколу: ошибка блокирует утверждение, предупреждение — нет. */
public record Issue(Severity severity, String text) {

    public enum Severity {
        ERROR("ошибка"),
        WARNING("предупреждение");

        private final String title;

        Severity(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    public static Issue error(String text) {
        return new Issue(Severity.ERROR, text);
    }

    public static Issue warning(String text) {
        return new Issue(Severity.WARNING, text);
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }
}
