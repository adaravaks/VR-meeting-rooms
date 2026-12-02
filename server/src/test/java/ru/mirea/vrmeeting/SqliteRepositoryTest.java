package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.journal.JournalParser;
import ru.mirea.vrmeeting.journal.ParsedJournal;
import ru.mirea.vrmeeting.protocol.ProtocolFormatter;
import ru.mirea.vrmeeting.room.MeetingRoom;
import ru.mirea.vrmeeting.storage.Database;
import ru.mirea.vrmeeting.storage.ParticipantHistory;
import ru.mirea.vrmeeting.storage.SqliteMeetingRepository;
import ru.mirea.vrmeeting.storage.StorageException;

@DisplayName("Физическая модель данных: хранение совещаний в SQLite")
class SqliteRepositoryTest {
    @TempDir
    Path dir;
    private Database db;

    @BeforeEach
    void open() {
        db = Database.open(dir.resolve("test.db").toString());
    }

    @AfterEach
    void close() {
        db.close();
    }

    private static Meeting replay(String file) throws Exception {
        ParsedJournal journal = new JournalParser().parse(Path.of("../core/data/" + file));
        MeetingRoom room = MeetingRoom.standard(journal.meeting());
        journal.events().forEach(room::dispatch);
        return room.meeting();
    }

    private long count(String table) throws SQLException {
        try (Statement s = db.connection().createStatement();
             var rs = s.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    @DisplayName("после сохранения и чтения из базы протокол и сведения об участии не меняются")
    void roundTrip() throws Exception {
        Meeting original = replay("meeting_ok.txt");
        new SqliteMeetingRepository(db).save(original);
        String protocol = new ProtocolFormatter().format(original.protocol().orElseThrow(), original);

        SqliteMeetingRepository fresh = new SqliteMeetingRepository(db);   // пустой кэш — чтение из таблиц
        Meeting loaded = fresh.findById(original.id()).orElseThrow();
        assertEquals(protocol, new ProtocolFormatter().format(loaded.protocol().orElseThrow(), loaded));
        String history = new ParticipantHistory(fresh).describe(original.id(), 4).orElseThrow();
        assertTrue(history.contains("Присутствие по протоколу: 55 мин из 58, присутствовал(а)"));
    }

    @Test
    @DisplayName("в таблицах столько строк, сколько записей в модели (таблица 2.2)")
    void rowCounts() throws Exception {
        new SqliteMeetingRepository(db).save(replay("meeting_ok.txt"));
        assertEquals(6, count("participation"));
        assertEquals(7, count("connection_session"));   // у Петровой Е.Н. два сеанса
        assertEquals(7, count("seat_occupation"));
        assertEquals(3, count("speak_request"));
        assertEquals(4, count("decision"));
        assertEquals(1, count("protocol"));
        assertEquals(8, count("seat"));
    }

    @Test
    @DisplayName("повторное сохранение изменяет строки, а не добавляет новые")
    void updatesInsteadOfInserts() throws Exception {
        SqliteMeetingRepository repo = new SqliteMeetingRepository(db);
        Meeting m = replay("meeting_ok.txt");
        repo.save(m);
        repo.save(m);
        assertEquals(7, count("connection_session"));
        try (Statement s = db.connection().createStatement();
             var rs = s.executeQuery("SELECT status, approved_at FROM protocol")) {
            rs.next();
            assertEquals("APPROVED", rs.getString(1));
            assertEquals("11:01", rs.getString(2));
        }
    }

    @Test
    @DisplayName("решение с ответственным вне совещания не сохраняется, транзакция откатывается")
    void integrityViolationRollsBack() throws Exception {
        SqliteMeetingRepository repo = new SqliteMeetingRepository(db);
        StorageException e = assertThrows(StorageException.class, () -> repo.save(replay("meeting_errors.txt")));
        assertTrue(e.getMessage().contains("NOT NULL constraint failed: decision"), e.getMessage());
        assertEquals(0, count("meeting"));
    }

    @Test
    @DisplayName("ограничения CHECK и UNIQUE отклоняют противоречивые данные")
    void constraints() throws Exception {
        new SqliteMeetingRepository(db).save(replay("meeting_ok.txt"));
        List<String> invalid = List.of(
                // слово предоставлено, но не указано кем
                "INSERT INTO speak_request (participation_id, raised_at, closed_at, outcome) "
                        + "VALUES (1, '10:00', '10:01', 'FLOOR_GIVEN')",
                // второй организатор в том же совещании
                "INSERT INTO participation (meeting_id, user_id, role) VALUES (1, 99, 'ORGANIZER')",
                // выход раньше входа
                "INSERT INTO connection_session (participation_id, joined_at, left_at) VALUES (1, '10:30', '10:00')",
                // несуществующее место
                "INSERT INTO seat_occupation (session_id, seat_number, started_at, reason) "
                        + "VALUES (1, 12, '10:00', 'FIRST_FREE')",
                // дата 31 февраля
                "UPDATE decision SET deadline = '2026-02-31' WHERE id = 1");
        for (String sql : invalid) {
            assertThrows(SQLException.class, () -> {
                try (Statement s = db.connection().createStatement()) {
                    s.executeUpdate(sql);
                }
            }, sql);
        }
    }

    @Test
    @DisplayName("поиск по коду приглашения, по участнику и список совещаний")
    void queries() throws Exception {
        SqliteMeetingRepository repo = new SqliteMeetingRepository(db);
        Meeting m = replay("meeting_ok.txt");
        m.assignInviteCode("K7Q2MX");
        repo.save(m);
        SqliteMeetingRepository fresh = new SqliteMeetingRepository(db);
        assertEquals(m.id(), fresh.findByInviteCode("K7Q2MX").orElseThrow().id());
        assertEquals(1, fresh.findByParticipant(4).size());
        assertEquals(Meeting.Status.ENDED, fresh.listMeetings().get(0).status());
        assertEquals(2, fresh.nextMeetingId());
        assertTrue(Files.size(dir.resolve("test.db")) > 0);
    }
}
