package ru.mirea.vrmeeting.live;

/** Отклонённый запрос клиента: код ответа HTTP и понятное пользователю сообщение. */
public class RequestException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final int status;

    public RequestException(int status, String message) {
        super(message);
        this.status = status;
    }

    public static RequestException badRequest(String message) {
        return new RequestException(400, message);
    }

    public int status() {
        return status;
    }
}
