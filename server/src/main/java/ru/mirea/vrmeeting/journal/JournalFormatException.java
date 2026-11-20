package ru.mirea.vrmeeting.journal;

/** Ошибка в заголовке журнала, после которой воспроизводить встречу нельзя. */
public class JournalFormatException extends Exception {
    private static final long serialVersionUID = 1L;

    public JournalFormatException(String message) {
        super(message);
    }
}
