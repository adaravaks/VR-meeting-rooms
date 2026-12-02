package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import ru.mirea.vrmeeting.app.Main;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.journal.JournalFormatException;
import ru.mirea.vrmeeting.journal.JournalParser;
import ru.mirea.vrmeeting.journal.MeetingEvent;
import ru.mirea.vrmeeting.journal.ParsedJournal;
import ru.mirea.vrmeeting.room.MeetingRoom;
import ru.mirea.vrmeeting.storage.InMemoryMeetingRepository;
import ru.mirea.vrmeeting.storage.ParticipantHistory;

@DisplayName("Воспроизведение журнала и сохраняемые сведения")
class JournalReplayTest {

    private static String expected(String name) throws IOException {
        try (InputStream in = JournalReplayTest.class.getResourceAsStream("/expected/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @DisplayName("вывод совпадает с процедурной версией на C++")
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"../core/data/meeting_ok.txt", "../core/data/meeting_errors.txt",
            "data/meeting_seats.txt"})
    void sameOutputAsProceduralVersion(String path) throws Exception {
        ParsedJournal journal = new JournalParser().parse(Path.of(path));
        assertEquals(expected(Path.of(path).getFileName().toString()), Main.replay(path, journal, -1));
    }

    @Test
    @DisplayName("по сохранённым записям восстанавливается участие Петровой во встрече")
    void participantHistory() throws Exception {
        ParsedJournal journal = new JournalParser().parse(Path.of("../core/data/meeting_ok.txt"));
        MeetingRoom room = MeetingRoom.standard(journal.meeting());
        journal.events().forEach(room::dispatch);
        InMemoryMeetingRepository repo = new InMemoryMeetingRepository();
        repo.save(room.meeting());

        Meeting stored = repo.findByParticipant(4).get(0);
        var p = stored.participationOf(4).orElseThrow();
        assertEquals(2, p.sessions().size());
        assertEquals(List.of(3, 3), p.sessions().stream()
                .map(s -> s.occupations().get(0).seat().number()).toList());
        assertEquals("слово предоставлено", p.speakRequests().get(0).outcome().title());
        String text = new ParticipantHistory(repo).describe(stored.id(), 4).orElseThrow();
        assertTrue(text.contains("Присутствие по протоколу: 55 мин из 58, присутствовал(а)"));
        assertTrue(text.contains("«Выпустить версию 1.4 после тестирования», срок 27.10.2026"));
    }

    @Test
    @DisplayName("ошибка в заголовке журнала прерывает чтение")
    void headerError() {
        JournalFormatException e = assertThrows(JournalFormatException.class,
                () -> new JournalParser().parse(List.of("MEETING|Тема|2026-10-20|10:00|11:00", "PARTICIPANT|x|ФИО|organizer")));
        assertEquals("строка 2: PARTICIPANT|id|ФИО|роль", e.getMessage());
    }

    static Stream<Arguments> invalidJournals() {
        String meeting = "MEETING|Тема|2026-10-20|10:00|11:00";
        String org = "PARTICIPANT|1|Орг|organizer";
        return Stream.of(
                Arguments.of("слишком большой идентификатор",
                        List.of(meeting, "PARTICIPANT|99999999999999999999|Х|participant"),
                        "строка 2: PARTICIPANT|id|ФИО|роль"),
                Arguments.of("идентификатор 0", List.of(meeting, "PARTICIPANT|0|Х|participant"),
                        "строка 2: идентификатор участника должен быть больше 0"),
                Arguments.of("повторный идентификатор", List.of(meeting, org, "PARTICIPANT|1|Дубль|participant"),
                        "строка 3: участник с идентификатором 1 уже указан"),
                Arguments.of("события не по порядку", List.of(meeting, org, "10:05|JOIN|1", "10:00|LEAVE|1"),
                        "строка 4: события должны идти в хронологическом порядке"),
                Arguments.of("31 февраля", List.of("MEETING|Тема|2026-02-31|10:00|11:00"),
                        "строка 1: неверная дата или время совещания"),
                Arguments.of("время 25:00", List.of("MEETING|Тема|2026-10-20|25:00|11:00"),
                        "строка 1: неверная дата или время совещания"));
    }

    @DisplayName("неверные входные данные отклоняются с номером строки")
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidJournals")
    void invalidInput(String name, List<String> lines, String message) {
        JournalFormatException e = assertThrows(JournalFormatException.class, () -> new JournalParser().parse(lines));
        assertEquals(message, e.getMessage());
    }

    @Test
    @DisplayName("событие без времени в формате ЧЧ:ММ — ошибка журнала")
    void badEventLine() {
        assertThrows(JournalFormatException.class, () -> new JournalParser()
                .parse(List.of("MEETING|Тема|2026-10-20|10:00|11:00", "10-00|JOIN|1")));
    }

    @Test
    @DisplayName("число событий в журнале совпадает с C++ версией (24)")
    void eventCount() throws Exception {
        List<MeetingEvent> events = new JournalParser().parse(Path.of("../core/data/meeting_ok.txt")).events();
        assertEquals(24, events.size());
        assertTrue(events.get(0) instanceof MeetingEvent.Join);
    }
}
