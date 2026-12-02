package ru.mirea.vrmeeting.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLContext;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.live.ClientChannel;
import ru.mirea.vrmeeting.live.LiveMeetingService;
import ru.mirea.vrmeeting.live.RequestException;

/**
 * HTTP-сервер на встроенном в JDK com.sun.net.httpserver: отдаёт страницы клиента из
 * ресурсов /web, принимает запросы API и держит потоки событий (Server-Sent Events).
 */
public final class WebServer {
    private static final int MAX_BODY = 64 * 1024 * 1024;
    private static final Map<String, String> TYPES = Map.of(
            "html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "png", "image/png", "jpg", "image/jpeg",
            "svg", "image/svg+xml", "json", "application/json; charset=utf-8", "ico", "image/x-icon");

    private final HttpServer server;
    private final LiveMeetingService service;
    private final ExecutorService executor = Executors.newCachedThreadPool();

    public WebServer(LiveMeetingService service, int port, SSLContext ssl) throws IOException {
        this.service = service;
        if (ssl != null) {
            HttpsServer https = HttpsServer.create(new InetSocketAddress(port), 0);
            https.setHttpsConfigurator(new HttpsConfigurator(ssl));
            server = https;
        } else {
            server = HttpServer.create(new InetSocketAddress(port), 0);
        }
        server.createContext("/", this::handle);
        server.setExecutor(executor);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    // ---------------------------------------------------------------- маршрутизация

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            if (path.startsWith("/api/")) {
                api(ex, path.substring(5).split("/"));
            } else {
                staticFile(ex, path);
            }
        } catch (RequestException e) {
            sendJson(ex, e.status(), Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {     // в том числе StorageException
            // подробности — только в журнал сервера; браузер получает общее сообщение
            e.printStackTrace();
            sendJson(ex, 500, Map.of("error", "внутренняя ошибка сервера, действие не выполнено"));
        } finally {
            ex.close();
        }
    }

    private void api(HttpExchange ex, String[] p) throws IOException {
        String method = ex.getRequestMethod();
        Map<String, String> q = query(ex.getRequestURI());
        String token = q.get("token");
        String route = method + " " + p[0] + (p.length > 1 ? "/" + p[1] : "");
        switch (route) {
            case "GET users" -> sendJson(ex, 200, service.users());
            case "POST users" -> sendJson(ex, 201, service.createUser(body(ex)));
            case "GET meetings" -> sendJson(ex, 200, service.meetingList());
            case "POST meetings" -> {
                Meeting m = service.createMeeting(body(ex));
                sendJson(ex, 201, Map.of("id", m.id(), "inviteCode", m.inviteCode()));
            }
            case "GET live/events" -> events(ex, token, q);
            case "POST live/action" -> sendJson(ex, 200, Map.of("log", service.action(token, body(ex))));
            case "POST live/pose" -> {
                service.pose(token, body(ex));
                sendEmpty(ex);
            }
            case "POST live/signal" -> {
                service.signal(token, body(ex));
                sendEmpty(ex);
            }
            case "POST live/pointer" -> {
                service.pointer(token, body(ex));
                sendEmpty(ex);
            }
            case "POST live/slides" -> {
                service.uploadSlides(token, body(ex));
                sendEmpty(ex);
            }
            case "POST live/slide" -> {
                service.showSlide(token, body(ex));
                sendEmpty(ex);
            }
            case "GET live/slide" -> {
                int index = Integer.parseInt(q.getOrDefault("n", "0"));
                var slide = service.slide(token, index)
                        .orElseThrow(() -> new RequestException(404, "слайда нет"));
                send(ex, 200, slide.contentType(), slide.data());
            }
            default -> {
                if (route.startsWith("POST code/") && p.length == 3 && p[2].equals("join")) {
                    long userId = LiveMeetingService.number(body(ex), "userId");
                    sendJson(ex, 200, Map.of("token", service.join(p[1], userId)));
                } else if (method.equals("GET") && p[0].equals("meetings") && p.length >= 2) {
                    meetingResource(ex, p);
                } else if (route.startsWith("GET code/")) {
                    sendJson(ex, 200, codeInfo(service.meetingByCode(p[1])));
                } else {
                    throw new RequestException(404, "нет такого адреса API: " + method + " /api/" + String.join("/", p));
                }
            }
        }
    }

    /** GET /api/meetings/{id}[/protocol | /journal | /history/{userId}] — сведения после встречи. */
    private void meetingResource(HttpExchange ex, String[] p) throws IOException {
        long id = pathNumber(p[1]);
        Meeting m = service.meetingById(id);
        String what = p.length > 2 ? p[2] : "";
        if (p.length > (what.equals("history") ? 4 : 3)) {
            throw new RequestException(404, "нет такого адреса API: /api/" + String.join("/", p));
        }
        switch (what) {
            case "" -> sendJson(ex, 200, codeInfo(m));
            case "protocol" -> sendText(ex, service.protocolText(id));
            case "journal" -> {
                java.nio.file.Path journal = service.journalPath(id);
                if (!java.nio.file.Files.exists(journal)) {
                    throw new RequestException(404, "журнал совещания ещё не начат");
                }
                sendText(ex, java.nio.file.Files.readString(journal, StandardCharsets.UTF_8));
            }
            case "history" -> {
                if (p.length < 4) {
                    throw new RequestException(404, "укажите участника: /api/meetings/" + id + "/history/{userId}");
                }
                sendText(ex, service.historyText(id, pathNumber(p[3])));
            }
            default -> throw new RequestException(404, "нет такого адреса API: /api/" + String.join("/", p));
        }
    }

    private static long pathNumber(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw new RequestException(404, "неверный идентификатор в адресе: " + s);
        }
    }

    private static Map<String, Object> codeInfo(Meeting m) {
        Map<String, Object> info = new HashMap<>();
        info.put("id", m.id());
        info.put("topic", m.topic());
        info.put("date", m.date().toString());
        info.put("start", m.plannedStart().toString());
        info.put("end", m.plannedEnd().toString());
        info.put("inviteCode", m.inviteCode());
        info.put("status", m.status().name());
        info.put("statusTitle", m.status().title());
        info.put("participants", m.participations().stream().map(p -> Map.of(
                "userId", p.user().id(), "name", p.name(), "role", p.role().name(),
                "roleTitle", p.role().title())).toList());
        return info;
    }

    /** Поток событий: держит соединение и пишет сообщения из очереди канала. */
    private void events(HttpExchange ex, String token, Map<String, String> q) throws IOException {
        int avatar = Integer.parseInt(q.getOrDefault("avatar", "0"));
        ClientChannel channel = service.connect(token, avatar);
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, 0);
        OutputStream out = ex.getResponseBody();
        try {
            out.write("retry: 1500\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            while (channel.isOpen()) {
                String msg = channel.next(2_500);
                if (msg == null) {
                    msg = ": ping\n\n";               // проверка, что соединение живо
                } else if (ClientChannel.isClose(msg)) {
                    break;
                }
                out.write(msg.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            // браузер закрыл вкладку или пропала сеть
        } finally {
            channel.close();
            service.disconnected(channel);
        }
    }

    // ---------------------------------------------------------------- статические файлы

    private void staticFile(HttpExchange ex, String path) throws IOException {
        if (path.equals("/")) {
            path = "/index.html";
        }
        if (path.contains("..")) {
            throw new RequestException(400, "недопустимый путь");
        }
        try (InputStream in = WebServer.class.getResourceAsStream("/web" + path)) {
            if (in == null) {
                throw new RequestException(404, "файл не найден: " + path);
            }
            String ext = path.substring(path.lastIndexOf('.') + 1);
            ex.getResponseHeaders().set("Cache-Control", "no-cache");
            send(ex, 200, TYPES.getOrDefault(ext, "application/octet-stream"), in.readAllBytes());
        }
    }

    // ---------------------------------------------------------------- ввод и вывод

    private static Map<String, Object> body(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > MAX_BODY) {
                    throw new RequestException(413, "слишком большой запрос");
                }
            }
            String text = buf.toString(StandardCharsets.UTF_8);
            return Json.parseObject(text.isBlank() ? "{}" : text);
        }
    }

    private static Map<String, String> query(URI uri) {
        Map<String, String> q = new HashMap<>();
        String raw = uri.getRawQuery();
        if (raw != null) {
            for (String pair : raw.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    q.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                            URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                }
            }
        }
        return q;
    }

    private static void sendJson(HttpExchange ex, int status, Object value) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.write(value).getBytes(StandardCharsets.UTF_8));
    }

    private static void sendText(HttpExchange ex, String text) throws IOException {
        send(ex, 200, "text/plain; charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendEmpty(HttpExchange ex) throws IOException {
        ex.sendResponseHeaders(204, -1);
    }

    private static void send(HttpExchange ex, int status, String type, byte[] data) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, data.length == 0 ? -1 : data.length);
        if (data.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(data);
            }
        }
    }
}
