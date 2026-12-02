package ru.mirea.vrmeeting.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.ConnectionSession;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Protocol;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;
import ru.mirea.vrmeeting.domain.SeatOccupation;
import ru.mirea.vrmeeting.domain.SpeakRequest;
import ru.mirea.vrmeeting.domain.User;
import ru.mirea.vrmeeting.protocol.ProtocolBuilder;

/**
 * Хранение совещаний в SQLite. Объекты предметной области сопоставляются со строками
 * таблиц через карту идентификаторов: при сохранении новые объекты добавляются (INSERT),
 * а у уже сохранённых обновляются изменившиеся поля (UPDATE) — например, время выхода
 * у закрытого сеанса или исход заявки. Всё совещание сохраняется в одной транзакции.
 */
public class SqliteMeetingRepository implements MeetingRepository {
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final Database db;
    private final RoomLayout layout = RoomLayout.standard(8);
    /** Объект предметной области → первичный ключ его строки. */
    private final Map<Object, Long> ids = new IdentityHashMap<>();
    /** Загруженные и сохранённые совещания: один экземпляр на идентификатор. */
    private final Map<Long, Meeting> loaded = new HashMap<>();

    public SqliteMeetingRepository(Database db) {
        this.db = db;
    }

    // ------------------------------------------------------------------ запись

    @Override
    public synchronized void save(Meeting m) {
        Connection c = db.connection();
        Map<Object, Long> added = new IdentityHashMap<>();
        try {
            c.setAutoCommit(false);
            saveMeeting(m, added);
            for (Participation p : m.participations()) {
                saveParticipation(p, added);
            }
            for (AgendaItem item : m.agendaInOrder()) {
                saveAgendaItem(m, item, added);
            }
            for (Participation p : m.participations()) {
                for (ConnectionSession s : p.sessions()) {
                    saveSession(s, added);
                }
                for (SpeakRequest r : p.speakRequests()) {
                    saveRequest(r, added);
                }
            }
            for (Decision d : m.decisions()) {
                saveDecision(m, d, added);
            }
            if (m.protocol().isPresent()) {
                saveProtocol(m, m.protocol().get(), added);
            }
            c.commit();
            ids.putAll(added);
            loaded.put(m.id(), m);
        } catch (SQLException e) {
            rollback(c);
            throw new StorageException("совещание не сохранено: " + e.getMessage(), e);
        } finally {
            autoCommit(c);
        }
    }

    private Long id(Object o, Map<Object, Long> added) {
        Long id = ids.get(o);
        return id != null ? id : added.get(o);
    }

    /** Выполнить INSERT … RETURNING id и вернуть первичный ключ новой строки. */
    private long insert(PreparedStatement ps) throws SQLException {
        try (ResultSet keys = ps.executeQuery()) {
            keys.next();
            return keys.getLong(1);
        }
    }

    /** Вставка новой строки дополняется RETURNING id (драйвер не поддерживает getGeneratedKeys). */
    private PreparedStatement prepare(String sql) throws SQLException {
        boolean returnsKey = sql.startsWith("INSERT") && !sql.contains("ON CONFLICT");
        return db.connection().prepareStatement(returnsKey ? sql + " RETURNING id" : sql);
    }

    private void saveMeeting(Meeting m, Map<Object, Long> added) throws SQLException {
        try (PreparedStatement ps = prepare("""
                INSERT INTO meeting (id, topic, meeting_date, planned_start, planned_end, actual_start,
                                     actual_end, invite_code, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET actual_start = excluded.actual_start,
                    actual_end = excluded.actual_end, invite_code = excluded.invite_code,
                    status = excluded.status""")) {
            ps.setLong(1, m.id());
            ps.setString(2, m.topic());
            ps.setString(3, m.date().toString());
            ps.setString(4, time(m.plannedStart()));
            ps.setString(5, time(m.plannedEnd()));
            ps.setString(6, time(m.actualStart()));
            ps.setString(7, time(m.actualEnd()));
            ps.setString(8, m.inviteCode());
            ps.setString(9, m.status().name());
            ps.executeUpdate();
        }
        added.putIfAbsent(m, m.id());
    }

    private void saveParticipation(Participation p, Map<Object, Long> added) throws SQLException {
        if (id(p, added) != null) {
            return;
        }
        User u = p.user();
        try (PreparedStatement ps = prepare("INSERT INTO app_user (id, full_name, email) VALUES (?, ?, ?) "
                + "ON CONFLICT (id) DO NOTHING")) {
            ps.setLong(1, u.id());
            ps.setString(2, u.fullName());
            ps.setString(3, u.email());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = prepare(
                "INSERT INTO participation (meeting_id, user_id, role) VALUES (?, ?, ?)")) {
            ps.setLong(1, p.meeting().id());
            ps.setLong(2, u.id());
            ps.setString(3, p.role().name());
            added.put(p, insert(ps));
        }
    }

    private Long participationId(Meeting m, long userId, Map<Object, Long> added) {
        return m.participationOf(userId).map(p -> id(p, added)).orElse(null);
    }

    private void saveAgendaItem(Meeting m, AgendaItem item, Map<Object, Long> added) throws SQLException {
        if (id(item, added) != null) {
            return;
        }
        try (PreparedStatement ps = prepare("INSERT INTO agenda_item (meeting_id, item_no, position, title, "
                + "speaker_id) VALUES (?, ?, ?, ?, ?)")) {
            ps.setLong(1, m.id());
            ps.setInt(2, item.id());
            ps.setInt(3, item.order());
            ps.setString(4, item.title());
            setLong(ps, 5, participationId(m, item.speakerUserId(), added));
            added.put(item, insert(ps));
        }
    }

    private void saveSession(ConnectionSession s, Map<Object, Long> added) throws SQLException {
        Long sid = id(s, added);
        if (sid == null) {
            try (PreparedStatement ps = prepare("INSERT INTO connection_session (participation_id, joined_at, "
                    + "left_at) VALUES (?, ?, ?)")) {
                ps.setLong(1, id(s.participation(), added));
                ps.setString(2, time(s.joinedAt()));
                ps.setString(3, time(s.leftAt()));
                sid = insert(ps);
                added.put(s, sid);
            }
        } else {
            try (PreparedStatement ps = prepare(
                    "UPDATE connection_session SET left_at = ? WHERE id = ? AND left_at IS NOT ?")) {
                ps.setString(1, time(s.leftAt()));
                ps.setLong(2, sid);
                ps.setString(3, time(s.leftAt()));
                ps.executeUpdate();
            }
        }
        for (SeatOccupation o : s.occupations()) {
            Long oid = id(o, added);
            if (oid == null) {
                try (PreparedStatement ps = prepare("INSERT INTO seat_occupation (session_id, seat_number, "
                        + "started_at, ended_at, reason) VALUES (?, ?, ?, ?, ?)")) {
                    ps.setLong(1, sid);
                    ps.setInt(2, o.seat().number());
                    ps.setString(3, time(o.from()));
                    ps.setString(4, time(o.to()));
                    ps.setString(5, o.reason().name());
                    added.put(o, insert(ps));
                }
            } else {
                try (PreparedStatement ps = prepare(
                        "UPDATE seat_occupation SET ended_at = ? WHERE id = ? AND ended_at IS NOT ?")) {
                    ps.setString(1, time(o.to()));
                    ps.setLong(2, oid);
                    ps.setString(3, time(o.to()));
                    ps.executeUpdate();
                }
            }
        }
    }

    private void saveRequest(SpeakRequest r, Map<Object, Long> added) throws SQLException {
        Long rid = id(r, added);
        Long grantedBy = r.grantedBy() == null ? null : id(r.grantedBy(), added);
        if (rid == null) {
            try (PreparedStatement ps = prepare("INSERT INTO speak_request (participation_id, raised_at, "
                    + "closed_at, outcome, granted_by_id) VALUES (?, ?, ?, ?, ?)")) {
                ps.setLong(1, id(r.participation(), added));
                ps.setString(2, time(r.raisedAt()));
                ps.setString(3, time(r.closedAt()));
                ps.setString(4, r.outcome().name());
                setLong(ps, 5, grantedBy);
                added.put(r, insert(ps));
            }
        } else {
            try (PreparedStatement ps = prepare("UPDATE speak_request SET closed_at = ?, outcome = ?, "
                    + "granted_by_id = ? WHERE id = ? AND outcome = 'WAITING' AND outcome <> ?")) {
                ps.setString(1, time(r.closedAt()));
                ps.setString(2, r.outcome().name());
                setLong(ps, 3, grantedBy);
                ps.setLong(4, rid);
                ps.setString(5, r.outcome().name());
                ps.executeUpdate();
            }
        }
    }

    private void saveDecision(Meeting m, Decision d, Map<Object, Long> added) throws SQLException {
        if (id(d, added) != null) {
            return;
        }
        Long itemId = m.agendaItem(d.agendaItemId()).map(item -> id(item, added)).orElse(null);
        try (PreparedStatement ps = prepare("INSERT INTO decision (agenda_item_id, text, responsible_id, "
                + "deadline, recorded_at, recorded_by_id) VALUES (?, ?, ?, ?, ?, ?)")) {
            setLong(ps, 1, itemId);                         // NULL нарушит NOT NULL: пункта нет
            ps.setString(2, d.text());
            setLong(ps, 3, participationId(m, d.responsibleUserId(), added));  // NULL: не участник
            ps.setString(4, d.deadline() == null ? null : d.deadline().toString());
            ps.setString(5, time(d.recordedAt()));
            ps.setLong(6, id(d.recordedBy(), added));
            added.put(d, insert(ps));
        }
    }

    private void saveProtocol(Meeting m, Protocol p, Map<Object, Long> added) throws SQLException {
        Long approvedBy = p.approvedBy() == null ? null : id(p.approvedBy(), added);
        Long pid = id(p, added);
        if (pid == null) {
            try (PreparedStatement ps = prepare("INSERT INTO protocol (meeting_id, created_at, status, "
                    + "approved_by_id, approved_at) VALUES (?, ?, ?, ?, ?)")) {
                ps.setLong(1, m.id());
                ps.setString(2, time(m.effectiveEnd()));
                ps.setString(3, p.status().name());
                setLong(ps, 4, approvedBy);
                ps.setString(5, time(p.approvedAt()));
                added.put(p, insert(ps));
            }
        } else {
            try (PreparedStatement ps = prepare("UPDATE protocol SET status = ?, approved_by_id = ?, "
                    + "approved_at = ? WHERE id = ? AND status <> ?")) {
                ps.setString(1, p.status().name());
                setLong(ps, 2, approvedBy);
                ps.setString(3, time(p.approvedAt()));
                ps.setLong(4, pid);
                ps.setString(5, p.status().name());
                ps.executeUpdate();
            }
        }
    }

    // ------------------------------------------------------------------ чтение

    @Override
    public synchronized Optional<Meeting> findById(long id) {
        Meeting cached = loaded.get(id);
        if (cached != null) {
            return Optional.of(cached);
        }
        try {
            Optional<Meeting> m = load(id);
            m.ifPresent(meeting -> loaded.put(id, meeting));
            return m;
        } catch (SQLException e) {
            throw new StorageException("ошибка чтения совещания " + id, e);
        }
    }

    private Optional<Meeting> load(long meetingId) throws SQLException {
        Connection c = db.connection();
        Meeting m;
        String actualStart;
        String actualEnd;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM meeting WHERE id = ?")) {
            ps.setLong(1, meetingId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                m = new Meeting(meetingId, rs.getString("topic"), LocalDate.parse(rs.getString("meeting_date")),
                        LocalTime.parse(rs.getString("planned_start")), LocalTime.parse(rs.getString("planned_end")));
                m.assignInviteCode(rs.getString("invite_code"));
                actualStart = rs.getString("actual_start");
                actualEnd = rs.getString("actual_end");
            }
        }
        ids.put(m, meetingId);
        Map<Long, Participation> byId = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT p.id, p.role, u.id AS user_id, u.full_name, u.email
                FROM participation p JOIN app_user u ON u.id = p.user_id
                WHERE p.meeting_id = ? ORDER BY p.id""")) {
            ps.setLong(1, meetingId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Participation p = m.addParticipant(new User(rs.getLong("user_id"), rs.getString("full_name"),
                            rs.getString("email")), Role.valueOf(rs.getString("role")));
                    ids.put(p, rs.getLong("id"));
                    byId.put(rs.getLong("id"), p);
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM agenda_item WHERE meeting_id = ? ORDER BY position")) {
            ps.setLong(1, meetingId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long speaker = rs.getLong("speaker_id");
                    long speakerUser = rs.wasNull() ? 0 : byId.get(speaker).user().id();
                    AgendaItem item = m.addAgendaItem(rs.getInt("item_no"), rs.getInt("position"),
                            rs.getString("title"), speakerUser);
                    ids.put(item, rs.getLong("id"));
                }
            }
        }
        if (actualStart != null) {
            m.markStarted(LocalTime.parse(actualStart));
        }
        for (Map.Entry<Long, Participation> e : byId.entrySet()) {
            loadSessions(e.getKey(), e.getValue());
            loadRequests(e.getKey(), e.getValue(), byId);
        }
        try (PreparedStatement ps = c.prepareStatement("""
                SELECT d.*, a.item_no FROM decision d JOIN agenda_item a ON a.id = d.agenda_item_id
                WHERE a.meeting_id = ? ORDER BY d.recorded_at, d.id""")) {
            ps.setLong(1, meetingId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Decision d = new Decision(rs.getInt("item_no"), rs.getString("text"),
                            byId.get(rs.getLong("responsible_id")).user().id(),
                            rs.getString("deadline") == null ? "" : rs.getString("deadline"),
                            byId.get(rs.getLong("recorded_by_id")), LocalTime.parse(rs.getString("recorded_at")));
                    m.addDecision(d);
                    ids.put(d, rs.getLong("id"));
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM protocol WHERE meeting_id = ?")) {
            ps.setLong(1, meetingId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    m.markEnded(LocalTime.parse(actualEnd));
                    Protocol p = ProtocolBuilder.standard().build(m);   // присутствие и замечания — расчётные
                    if ("APPROVED".equals(rs.getString("status"))) {
                        p.approve(byId.get(rs.getLong("approved_by_id")),
                                LocalTime.parse(rs.getString("approved_at")));
                    }
                    m.attachProtocol(p);
                    ids.put(p, rs.getLong("id"));
                }
            }
        }
        return Optional.of(m);
    }

    private void loadSessions(long participationId, Participation p) throws SQLException {
        Connection c = db.connection();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT * FROM connection_session WHERE participation_id = ? ORDER BY joined_at, id")) {
            ps.setLong(1, participationId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long sessionId = rs.getLong("id");
                    LocalTime joined = LocalTime.parse(rs.getString("joined_at"));
                    String left = rs.getString("left_at");
                    ConnectionSession session = null;
                    try (PreparedStatement os = c.prepareStatement(
                            "SELECT * FROM seat_occupation WHERE session_id = ? ORDER BY started_at, id")) {
                        os.setLong(1, sessionId);
                        try (ResultSet o = os.executeQuery()) {
                            while (o.next()) {
                                Seat seat = layout.seat(o.getInt("seat_number")).orElseThrow();
                                SeatOccupation.Reason reason = SeatOccupation.Reason.valueOf(o.getString("reason"));
                                LocalTime from = LocalTime.parse(o.getString("started_at"));
                                if (session == null) {
                                    session = p.connect(joined, seat, reason);
                                    ids.put(session, sessionId);
                                    ids.put(session.occupations().get(0), o.getLong("id"));
                                } else {
                                    ids.put(session.occupy(seat, from, reason), o.getLong("id"));
                                }
                            }
                        }
                    }
                    if (session != null && left != null) {
                        session.close(LocalTime.parse(left));
                    }
                }
            }
        }
    }

    private void loadRequests(long participationId, Participation p, Map<Long, Participation> byId)
            throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT * FROM speak_request WHERE participation_id = ? ORDER BY raised_at, id")) {
            ps.setLong(1, participationId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SpeakRequest r = p.newSpeakRequest(LocalTime.parse(rs.getString("raised_at")));
                    SpeakRequest.Outcome outcome = SpeakRequest.Outcome.valueOf(rs.getString("outcome"));
                    String closed = rs.getString("closed_at");
                    if (outcome == SpeakRequest.Outcome.FLOOR_GIVEN) {
                        r.grantFloor(byId.get(rs.getLong("granted_by_id")), LocalTime.parse(closed));
                    } else if (closed != null) {
                        r.close(outcome, LocalTime.parse(closed));
                    }
                    ids.put(r, rs.getLong("id"));
                }
            }
        }
    }

    @Override
    public synchronized Optional<Meeting> findByInviteCode(String code) {
        Optional<Long> id = queryIds("SELECT id FROM meeting WHERE invite_code = ?", code).stream().findFirst();
        return id.flatMap(this::findById);
    }

    @Override
    public synchronized List<Meeting> findByParticipant(long userId) {
        List<Meeting> result = new ArrayList<>();
        for (long id : queryIds("SELECT DISTINCT meeting_id FROM participation WHERE user_id = ? "
                + "ORDER BY meeting_id", userId)) {
            findById(id).ifPresent(result::add);
        }
        return result;
    }

    @Override
    public synchronized List<MeetingSummary> listMeetings() {
        List<MeetingSummary> list = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement("""
                SELECT m.id, m.topic, m.meeting_date, m.invite_code, m.status, COUNT(p.id) AS participants
                FROM meeting m LEFT JOIN participation p ON p.meeting_id = m.id
                GROUP BY m.id ORDER BY m.id DESC""");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new MeetingSummary(rs.getLong("id"), rs.getString("topic"),
                        LocalDate.parse(rs.getString("meeting_date")), rs.getString("invite_code"),
                        Meeting.Status.valueOf(rs.getString("status")), rs.getInt("participants")));
            }
            return list;
        } catch (SQLException e) {
            throw new StorageException("ошибка чтения списка совещаний", e);
        }
    }

    @Override
    public synchronized long nextMeetingId() {
        return queryIds("SELECT COALESCE(MAX(id), 0) + 1 FROM meeting").get(0);
    }

    private List<Long> queryIds(String sql, Object... args) {
        try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            List<Long> result = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getLong(1));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new StorageException("ошибка запроса", e);
        }
    }

    // ------------------------------------------------------------------ служебное

    private static String time(LocalTime t) {
        return t == null ? null : t.format(HM);
    }

    private static void setLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setLong(index, value);
        }
    }

    private static void rollback(Connection c) {
        try {
            c.rollback();
        } catch (SQLException ignored) {
            // исходная ошибка важнее ошибки отката
        }
    }

    private static void autoCommit(Connection c) {
        try {
            c.setAutoCommit(true);
        } catch (SQLException ignored) {
            // соединение уже в нерабочем состоянии — следующая операция сообщит об ошибке
        }
    }
}
