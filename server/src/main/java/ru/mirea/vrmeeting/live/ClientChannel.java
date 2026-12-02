package ru.mirea.vrmeeting.live;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import ru.mirea.vrmeeting.web.Json;

/**
 * Поток событий сервера к одному браузеру (Server-Sent Events). Сообщения складываются в
 * очередь, а обработчик HTTP-запроса забирает их и пишет в открытое соединение.
 */
public final class ClientChannel {
    private static final String CLOSE = "";

    private final String token;
    private final long userId;
    private final BlockingQueue<String> queue = new LinkedBlockingQueue<>();
    private volatile boolean open = true;

    ClientChannel(String token, long userId) {
        this.token = token;
        this.userId = userId;
    }

    public void send(String event, Object data) {
        if (open) {
            queue.offer("event: " + event + "\ndata: " + Json.write(data) + "\n\n");
        }
    }

    /** Следующее сообщение, null — по таймауту; пустая строка — канал закрыт. */
    public String next(long millis) throws InterruptedException {
        return queue.poll(millis, TimeUnit.MILLISECONDS);
    }

    public static boolean isClose(String message) {
        return CLOSE.equals(message);
    }

    public void close() {
        open = false;
        queue.offer(CLOSE);
    }

    public boolean isOpen() {
        return open;
    }

    public String token() {
        return token;
    }

    public long userId() {
        return userId;
    }
}
