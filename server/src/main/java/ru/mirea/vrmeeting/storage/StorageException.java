package ru.mirea.vrmeeting.storage;

/** Ошибка хранилища: СУБД отклонила операцию, например из-за нарушения ограничения целостности. */
public class StorageException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
