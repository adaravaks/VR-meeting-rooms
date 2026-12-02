package ru.mirea.vrmeeting.live;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.User;
import ru.mirea.vrmeeting.journal.MeetingEvent;
import ru.mirea.vrmeeting.protocol.ProtocolFormatter;
import ru.mirea.vrmeeting.room.MeetingRoom;
import ru.mirea.vrmeeting.storage.MeetingRepository;
import ru.mirea.vrmeeting.storage.ParticipantHistory;
import ru.mirea.vrmeeting.storage.UserRepository;

/**
 * Сервер совещаний: создание совещаний, вход по коду приглашения и обработка действий
 * участников во время встречи. Все проверки входных данных выполняются здесь, до того как
 * действие станет событием журнала.
 */
public final class LiveMeetingService {
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int MAX_SLIDES = 40;
    private static final int MAX_SLIDE_BYTES = 8 * 1024 * 1024;

    /** Вошедший участник: токен выдаётся при входе по коду и сопровождает все запросы. */
    public record Attendee(String token, LiveMeeting live, long userId) {
        public Participation participation() {
            return live.meeting().participationOf(userId).orElseThrow();
        }
    }

    private final MeetingRepository meetings;
    private final UserRepository users;
    private final MeetingClock clock;
    private final Path journalDir;
    private final long leaveGraceMillis;
    private final SecureRandom random = new SecureRandom();
    private final Map<Long, LiveMeeting> live = new ConcurrentHashMap<>();
    private final Map<String, Attendee> attendees = new ConcurrentHashMap<>();
    private final Map<String, ScheduledFuture<?>> pendingLeaves = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "leave-timer");
        t.setDaemon(true);
        return t;
    });

    public LiveMeetingService(MeetingRepository meetings, UserRepository users, MeetingClock clock,
                              Path journalDir, long leaveGraceMillis) {
        this.meetings = meetings;
        this.users = users;
        this.clock = clock;
        this.journalDir = journalDir;
        this.leaveGraceMillis = leaveGraceMillis;
    }

    // ---------------------------------------------------------------- справочник и список

    public List<User> users() {
        return users.findAll();
    }

    public User createUser(Map<String, Object> body) {
        String name = text(body, "fullName", 100, true);
        String email = text(body, "email", 100, false);
        if (!email.isEmpty() && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw RequestException.badRequest("неверный адрес электронной почты");
        }
        return users.create(name, email);
    }

    public List<Map<String, Object>> meetingList() {
        List<Map<String, Object>> list = new ArrayList<>();
        meetings.listMeetings().forEach(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.id());
            m.put("topic", s.topic());
            m.put("date", s.date().toString());
            m.put("inviteCode", s.inviteCode());
            m.put("status", s.status().name());
            m.put("statusTitle", s.status().title());
            m.put("participants", s.participants());
            list.add(m);
        });
        return list;
    }

    // ---------------------------------------------------------------- создание совещания

    public synchronized Meeting createMeeting(Map<String, Object> body) {
        String topic = text(body, "topic", 200, true);
        LocalDate date = parseDate(text(body, "date", 10, true));
        LocalTime start = parseTime(text(body, "start", 5, true));
        LocalTime end = parseTime(text(body, "end", 5, true));
        if (!start.isBefore(end)) {
            throw RequestException.badRequest("время окончания должно быть позже начала");
        }
        List<Map<String, Object>> people = list(body, "participants");
        if (people.size() < 2 || people.size() > MeetingRoom.CAPACITY) {
            throw RequestException.badRequest("в совещании должно быть от 2 до " + MeetingRoom.CAPACITY + " участников");
        }
        Meeting m = new Meeting(meetings.nextMeetingId(), topic, date, start, end);
        Set<Long> seen = new HashSet<>();
        int organizers = 0;
        int secretaries = 0;
        for (Map<String, Object> p : people) {
            long userId = number(p, "userId");
            User user = users.findById(userId)
                    .orElseThrow(() -> RequestException.badRequest("сотрудника " + userId + " нет в справочнике"));
            if (!seen.add(userId)) {
                throw RequestException.badRequest(user.fullName() + " указан(а) дважды");
            }
            if (user.fullName().contains("|")) {
                throw RequestException.badRequest("в ФИО недопустим символ «|»");
            }
            Role role = parseRole(String.valueOf(p.get("role")));
            organizers += role == Role.ORGANIZER ? 1 : 0;
            secretaries += role == Role.SECRETARY ? 1 : 0;
            m.addParticipant(user, role);
        }
        if (organizers != 1) {
            throw RequestException.badRequest("в совещании должен быть ровно один организатор");
        }
        if (secretaries > 1) {
            throw RequestException.badRequest("секретарь может быть только один");
        }
        List<Map<String, Object>> agenda = list(body, "agenda");
        if (agenda.isEmpty() || agenda.size() > 20) {
            throw RequestException.badRequest("в повестке должно быть от 1 до 20 пунктов");
        }
        for (int i = 0; i < agenda.size(); i++) {
            Map<String, Object> item = agenda.get(i);
            String title = text(item, "title", 200, true);
            long speaker = item.get("speakerUserId") == null ? 0 : number(item, "speakerUserId");
            if (speaker != 0 && m.participationOf(speaker).isEmpty()) {
                throw RequestException.badRequest("докладчик по пункту «" + title + "» не участник совещания");
            }
            m.addAgendaItem(i + 1, i + 1, title, speaker);
        }
        m.assignInviteCode(newInviteCode());
        meetings.save(m);
        return m;
    }

    private String newInviteCode() {
        while (true) {
            StringBuilder code = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            if (meetings.findByInviteCode(code.toString()).isEmpty()) {
                return code.toString();
            }
        }
    }

    // ---------------------------------------------------------------- вход по коду

    public Meeting meetingByCode(String code) {
        return meetings.findByInviteCode(code.trim().toUpperCase())
                .orElseThrow(() -> new RequestException(404, "совещание с кодом " + code + " не найдено"));
    }

    public Meeting meetingById(long id) {
        return meetings.findById(id).orElseThrow(() -> new RequestException(404, "совещание " + id + " не найдено"));
    }

    public synchronized String join(String code, long userId) {
        Meeting m = meetingByCode(code);
        if (m.status() == Meeting.Status.ENDED) {
            throw new RequestException(409, "совещание уже завершено");
        }
        if (m.participationOf(userId).isEmpty()) {
            throw new RequestException(403, "вы не включены в список участников этого совещания");
        }
        LiveMeeting lm = live.computeIfAbsent(m.id(),
                id -> new LiveMeeting(m, JournalWriter.open(journalPath(id), m), meetings, clock));
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        attendees.put(token, new Attendee(token, lm, userId));
        return token;
    }

    public Path journalPath(long meetingId) {
        return journalDir.resolve("meeting-" + meetingId + ".txt");
    }

    public Attendee attendee(String token) {
        Attendee a = token == null ? null : attendees.get(token);
        if (a == null) {
            throw new RequestException(401, "войдите в совещание по коду приглашения");
        }
        return a;
    }

    /**
     * Браузер открыл поток событий: участник подключается к переговорной (событие JOIN),
     * если ещё не подключён и встреча не завершена.
     */
    public ClientChannel connect(String token, int avatar) {
        Attendee a = attendee(token);
        ScheduledFuture<?> pending = pendingLeaves.remove(token);
        if (pending != null) {
            pending.cancel(false);
        }
        ClientChannel channel = new ClientChannel(token, a.userId());
        LiveMeeting lm = a.live();
        lm.attach(channel, Math.floorMod(avatar, 6));
        Participation p = a.participation();
        lm.broadcastExcept(a.userId(), "peer-joined", Map.of("userId", a.userId()));
        channel.send("hello", Map.of("userId", a.userId(), "name", p.name(), "role", p.role().name(),
                "meetingId", lm.meeting().id()));
        if (lm.meeting().status() != Meeting.Status.ENDED && !lm.isConnected(a.userId())) {
            List<String> log = lm.perform(a.userId(), MeetingEvent.Join::new);
            channel.send("result", Map.of("log", log));
        } else {
            lm.broadcastState();
        }
        return channel;
    }

    /** Соединение оборвалось: если браузер не переподключится за отведённое время — LEAVE. */
    public void disconnected(ClientChannel channel) {
        Attendee a = attendees.get(channel.token());
        if (a == null || !a.live().detach(channel)) {
            return;
        }
        a.live().broadcastExcept(a.userId(), "peer-left", Map.of("userId", a.userId()));
        pendingLeaves.put(channel.token(), scheduler.schedule(() -> {
            pendingLeaves.remove(channel.token());
            if (!a.live().hasChannel(a.userId()) && a.live().isConnected(a.userId())
                    && a.live().meeting().status() != Meeting.Status.ENDED) {
                a.live().perform(a.userId(), MeetingEvent.Leave::new);
            }
        }, leaveGraceMillis, TimeUnit.MILLISECONDS));
    }

    // ---------------------------------------------------------------- действия

    /** Действие участника: проверка входных данных и превращение в событие журнала. */
    public List<String> action(String token, Map<String, Object> body) {
        Attendee a = attendee(token);
        String type = text(body, "type", 20, true);
        LiveMeeting lm = a.live();
        LiveMeeting.EventFactory factory = switch (type) {
            case "RAISE" -> MeetingEvent.RaiseHand::new;
            case "LOWER" -> MeetingEvent.LowerHand::new;
            case "FLOOR" -> MeetingEvent.GiveFloor::new;
            case "END" -> MeetingEvent.End::new;
            case "APPROVE" -> MeetingEvent.Approve::new;
            case "LEAVE" -> MeetingEvent.Leave::new;
            case "SEAT" -> {
                int seat = (int) number(body, "seat");
                yield (t, line, uid) -> new MeetingEvent.ChooseSeat(t, line, uid, seat);
            }
            case "DECISION" -> decision(lm.meeting(), body);
            default -> throw RequestException.badRequest("неизвестное действие " + type);
        };
        return lm.perform(a.userId(), factory);
    }

    private LiveMeeting.EventFactory decision(Meeting m, Map<String, Object> body) {
        int item = (int) number(body, "itemId");
        if (m.agendaItem(item).isEmpty()) {
            throw RequestException.badRequest("пункта повестки " + item + " нет");
        }
        String text = text(body, "text", 300, true);
        long responsible = number(body, "responsibleUserId");
        if (m.participationOf(responsible).isEmpty()) {
            throw RequestException.badRequest("ответственный должен быть участником совещания");
        }
        // Входной контроль: то, что в журнале попало бы в протокол как ошибка (нет срока, срок
        // раньше встречи), здесь отклоняется сразу — исправить решение после записи нельзя.
        String deadline = text(body, "deadline", 10, true);
        if (parseDate(deadline).isBefore(m.date())) {
            throw RequestException.badRequest("срок не может быть раньше даты совещания");
        }
        return (t, line, uid) -> new MeetingEvent.RecordDecision(t, line, uid, item, text, responsible, deadline);
    }

    /** Положение и поворот аватара — пересылаются остальным участникам. */
    public void pose(String token, Map<String, Object> body) {
        Attendee a = attendee(token);
        Map<String, Object> pose = new LinkedHashMap<>();
        pose.put("userId", a.userId());
        for (String key : List.of("x", "y", "z", "yaw", "pitch")) {
            double v = numberValue(body, key);
            if (Math.abs(v) > 100) {
                throw RequestException.badRequest("координата вне переговорной");
            }
            pose.put(key, v);
        }
        pose.put("vr", Boolean.TRUE.equals(body.get("vr")));
        a.live().broadcastExcept(a.userId(), "pose", pose);
    }

    /** Сообщение установления голосовой связи WebRTC — передаётся одному адресату. */
    public void signal(String token, Map<String, Object> body) {
        Attendee a = attendee(token);
        long to = number(body, "to");
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("from", a.userId());
        msg.put("data", body.get("data"));
        if (!a.live().sendTo(to, "signal", msg)) {
            throw new RequestException(404, "участник " + to + " не в сети");
        }
    }

    public void pointer(String token, Map<String, Object> body) {
        Attendee a = attendee(token);
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("userId", a.userId());
        msg.put("active", Boolean.TRUE.equals(body.get("active")));
        msg.put("u", Math.max(0, Math.min(1, numberValue(body, "u"))));
        msg.put("v", Math.max(0, Math.min(1, numberValue(body, "v"))));
        a.live().broadcastExcept(a.userId(), "pointer", msg);
    }

    // ---------------------------------------------------------------- слайды

    public void uploadSlides(String token, Map<String, Object> body) {
        Attendee a = attendee(token);
        if (a.participation().role() != Role.ORGANIZER) {
            throw new RequestException(403, "загружать слайды может организатор");
        }
        List<Object> images = rawList(body, "images");
        if (images.isEmpty() || images.size() > MAX_SLIDES) {
            throw RequestException.badRequest("нужно от 1 до " + MAX_SLIDES + " изображений");
        }
        List<LiveMeeting.Slide> slides = new ArrayList<>();
        for (Object o : images) {
            String url = String.valueOf(o);
            int comma = url.indexOf(',');
            if (!url.startsWith("data:image/") || comma < 0 || !url.substring(0, comma).endsWith(";base64")) {
                throw RequestException.badRequest("слайды принимаются в виде изображений PNG или JPEG");
            }
            String type = url.substring(5, url.indexOf(';'));
            if (!type.equals("image/png") && !type.equals("image/jpeg")) {
                throw RequestException.badRequest("формат " + type + " не поддерживается");
            }
            byte[] data = Base64.getDecoder().decode(url.substring(comma + 1));
            if (data.length > MAX_SLIDE_BYTES) {
                throw RequestException.badRequest("слайд больше 8 МБ");
            }
            slides.add(new LiveMeeting.Slide(type, data));
        }
        a.live().replaceSlides(slides);
    }

    public void showSlide(String token, Map<String, Object> body) {
        Attendee a = attendee(token);
        Participation who = a.participation();
        boolean speaker = a.live().room().currentSpeaker().map(p -> p == who).orElse(false);
        if (who.role() != Role.ORGANIZER && !speaker) {
            throw new RequestException(403, "листать слайды может организатор или выступающий");
        }
        a.live().showSlide((int) number(body, "index"));
    }

    public Optional<LiveMeeting.Slide> slide(String token, int index) {
        return attendee(token).live().slide(index);
    }

    // ---------------------------------------------------------------- после встречи

    public String protocolText(long meetingId) {
        Meeting m = meetingById(meetingId);
        return m.protocol().map(p -> new ProtocolFormatter().format(p, m))
                .orElseThrow(() -> new RequestException(404, "протокол ещё не сформирован"));
    }

    public String historyText(long meetingId, long userId) {
        return new ParticipantHistory(meetings).describe(meetingId, userId)
                .orElseThrow(() -> new RequestException(404, "нет сведений об участии"));
    }

    public Optional<LiveMeeting> live(long meetingId) {
        return Optional.ofNullable(live.get(meetingId));
    }

    // ---------------------------------------------------------------- разбор входных данных

    static String text(Map<String, Object> body, String key, int maxLength, boolean required) {
        Object v = body.get(key);
        String s = v == null ? "" : String.valueOf(v).trim();
        if (required && s.isEmpty()) {
            throw RequestException.badRequest("не заполнено поле " + key);
        }
        if (s.length() > maxLength) {
            throw RequestException.badRequest("поле " + key + " длиннее " + maxLength + " символов");
        }
        if (s.contains("|") || s.contains("\n") || s.contains("\r")) {
            throw RequestException.badRequest("в поле " + key + " недопустимы символ «|» и перевод строки");
        }
        return s;
    }

    public static long number(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v instanceof Number n) {
            return n.longValue() == n.doubleValue() ? n.longValue() : (long) Math.floor(n.doubleValue());
        }
        throw RequestException.badRequest("поле " + key + " должно быть числом");
    }

    static double numberValue(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        throw RequestException.badRequest("поле " + key + " должно быть числом");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> body, String key) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object o : rawList(body, key)) {
            if (!(o instanceof Map)) {
                throw RequestException.badRequest("элементы поля " + key + " должны быть объектами");
            }
            result.add((Map<String, Object>) o);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> rawList(Map<String, Object> body, String key) {
        Object v = body.get(key);
        if (!(v instanceof List)) {
            throw RequestException.badRequest("поле " + key + " должно быть списком");
        }
        return (List<Object>) v;
    }

    private static LocalDate parseDate(String s) {
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw RequestException.badRequest("неверная дата " + s + " (нужно ГГГГ-ММ-ДД)");
        }
    }

    private static LocalTime parseTime(String s) {
        try {
            return LocalTime.parse(s);
        } catch (DateTimeParseException e) {
            throw RequestException.badRequest("неверное время " + s + " (нужно ЧЧ:ММ)");
        }
    }

    private static Role parseRole(String s) {
        try {
            return Role.valueOf(s);
        } catch (IllegalArgumentException e) {
            throw RequestException.badRequest("неизвестная роль " + s);
        }
    }

    public MeetingClock clock() {
        return clock;
    }
}
