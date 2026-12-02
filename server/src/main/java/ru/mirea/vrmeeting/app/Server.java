package ru.mirea.vrmeeting.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

import ru.mirea.vrmeeting.live.LiveMeetingService;
import ru.mirea.vrmeeting.live.MeetingClock;
import ru.mirea.vrmeeting.storage.Database;
import ru.mirea.vrmeeting.storage.SqliteMeetingRepository;
import ru.mirea.vrmeeting.storage.SqliteUserRepository;
import ru.mirea.vrmeeting.storage.UserRepository;
import ru.mirea.vrmeeting.web.WebServer;

/**
 * Запуск сервера совещаний: java -jar meeting-server.jar serve [параметры].
 *
 * <pre>
 *   --port 8080          порт HTTP(S)
 *   --data var           каталог с базой данных meetings.db, журналами совещаний и ключом HTTPS
 *   --https              HTTPS с самоподписанным сертификатом (нужен для микрофона и VR
 *                        на других устройствах локальной сети; на localhost не нужен)
 *   --clock-speed 1      ускорение часов совещания (только для демонстрации и проверок)
 *   --clock-start ЧЧ:ММ  время, с которого идут часы совещания (только для демонстрации)
 * </pre>
 */
final class Server {
    private static final String KEY_PASSWORD = "vrmeeting";

    private Server() {
    }

    static void run(String[] args) throws Exception {
        int port = 8080;
        Path data = Path.of("var");
        boolean https = false;
        double speed = 1;
        java.time.LocalTime clockStart = null;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--data" -> data = Path.of(args[++i]);
                case "--https" -> https = true;
                case "--clock-speed" -> speed = Double.parseDouble(args[++i]);
                case "--clock-start" -> clockStart = java.time.LocalTime.parse(args[++i]);
                default -> throw new IllegalArgumentException("неизвестный параметр " + args[i]);
            }
        }
        Files.createDirectories(data);
        Database db = Database.open(data.resolve("meetings.db").toString());
        UserRepository users = new SqliteUserRepository(db);
        seedUsers(users);
        LiveMeetingService service = new LiveMeetingService(new SqliteMeetingRepository(db), users,
                new MeetingClock(Clock.systemDefaultZone(), speed, clockStart), data.resolve("journals"), 4000);
        WebServer web = new WebServer(service, port, https ? ssl(data) : null);
        web.start();
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        String scheme = https ? "https" : "http";
        out.println("Сервер совещаний запущен: " + scheme + "://localhost:" + port + "/");
        for (String ip : localAddresses()) {
            out.println("  в локальной сети: " + scheme + "://" + ip + ":" + port + "/");
        }
        out.println("База данных: " + data.resolve("meetings.db").toAbsolutePath());
        if (speed != 1) {
            out.println("Часы совещания ускорены в " + speed + " раз (режим демонстрации)");
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            web.stop();
            db.close();
        }));
    }

    /** Справочник сотрудников для первого запуска — те же люди, что в журналах примеров. */
    private static void seedUsers(UserRepository users) {
        if (!users.findAll().isEmpty()) {
            return;
        }
        String[][] people = {
            {"Смирнова А.В.", "smirnova@example.org"}, {"Козлов Д.С.", "kozlov@example.org"},
            {"Иванов П.Р.", "ivanov@example.org"}, {"Петрова Е.Н.", "petrova@example.org"},
            {"Орлов К.М.", "orlov@example.org"}, {"Фёдоров И.А.", "fedorov@example.org"}};
        for (String[] p : people) {
            users.create(p[0], p[1]);
        }
    }

    /** Самоподписанный сертификат создаётся утилитой keytool из JDK при первом запуске с --https. */
    private static SSLContext ssl(Path data) throws Exception {
        Path store = data.resolve("keystore.p12");
        if (!Files.exists(store)) {
            List<String> san = new ArrayList<>(List.of("dns:localhost", "ip:127.0.0.1"));
            localAddresses().forEach(ip -> san.add("ip:" + ip));
            Path keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
            Process p = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "meeting", "-keyalg", "RSA",
                    "-keysize", "2048", "-validity", "365", "-dname", "CN=VR meeting rooms", "-ext",
                    "SAN=" + String.join(",", san), "-storetype", "PKCS12", "-keystore", store.toString(),
                    "-storepass", KEY_PASSWORD, "-keypass", KEY_PASSWORD).inheritIO().start();
            if (p.waitFor() != 0) {
                throw new IOException("keytool не создал сертификат");
            }
        }
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            ks.load(in, KEY_PASSWORD.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, KEY_PASSWORD.toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }

    private static List<String> localAddresses() {
        List<String> result = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address) {
                        result.add(a.getHostAddress());
                    }
                }
            }
        } catch (IOException e) {
            // адреса сети — только подсказка в консоли
        }
        return result;
    }
}
