package ru.mirea.vrmeeting.journal;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.User;

/**
 * Чтение журнала совещания (формат как у процедурной версии). Заголовок (MEETING,
 * PARTICIPANT, AGENDA) создаёт объекты предметной области, строки событий —
 * объекты MeetingEvent через таблицу фабрик: новый тип события — одна строка в таблице.
 */
public class JournalParser {

    @FunctionalInterface
    private interface EventFactory {
        MeetingEvent create(LocalTime time, int line, long userId, String[] f);
    }

    private static final Map<String, EventFactory> FACTORIES = Map.of(
            "JOIN", (t, n, u, f) -> new MeetingEvent.Join(t, n, u),
            "LEAVE", (t, n, u, f) -> new MeetingEvent.Leave(t, n, u),
            "RAISE", (t, n, u, f) -> new MeetingEvent.RaiseHand(t, n, u),
            "LOWER", (t, n, u, f) -> new MeetingEvent.LowerHand(t, n, u),
            "FLOOR", (t, n, u, f) -> new MeetingEvent.GiveFloor(t, n, u),
            "SEAT", (t, n, u, f) -> new MeetingEvent.ChooseSeat(t, n, u, (int) toLong(field(f, 3), -1)),
            "DECISION", JournalParser::decision,
            "END", (t, n, u, f) -> new MeetingEvent.End(t, n, u),
            "APPROVE", (t, n, u, f) -> new MeetingEvent.Approve(t, n, u));

    private long nextMeetingId = 1;

    public ParsedJournal parse(Path path) throws IOException, JournalFormatException {
        return parse(Files.readAllLines(path, StandardCharsets.UTF_8));
    }

    public ParsedJournal parse(List<String> lines) throws JournalFormatException {
        Meeting meeting = null;
        List<MeetingEvent> events = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            int lineNo = i + 1;
            String line = lines.get(i);
            if (lineNo == 1 && line.startsWith("\uFEFF")) {
                line = line.substring(1);
            }
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split("\\|", -1);
            String where = "строка " + lineNo + ": ";
            switch (f[0]) {
                case "MEETING" -> {
                    if (f.length < 5) {
                        throw new JournalFormatException(where + "MEETING|тема|дата|начало|окончание");
                    }
                    try {
                        meeting = new Meeting(nextMeetingId++, f[1], LocalDate.parse(f[2]),
                                LocalTime.parse(f[3]), LocalTime.parse(f[4]));
                    } catch (DateTimeParseException e) {
                        throw new JournalFormatException(where + "дата ГГГГ-ММ-ДД, время ЧЧ:ММ");
                    }
                }
                case "PARTICIPANT" -> {
                    long id = f.length < 4 ? -1 : toLong(f[1], -1);
                    if (id < 0 || meeting == null) {
                        throw new JournalFormatException(where + "PARTICIPANT|id|ФИО|роль");
                    }
                    meeting.addParticipant(new User(id, f[2]), Role.fromCode(f[3]));
                }
                case "AGENDA" -> {
                    if (f.length < 5 || meeting == null || toLong(f[1], -1) < 0 || toLong(f[2], -1) < 0
                            || toLong(f[4], -1) < 0) {
                        throw new JournalFormatException(where + "AGENDA|id|порядок|формулировка|докладчик");
                    }
                    meeting.addAgendaItem((int) toLong(f[1], -1), (int) toLong(f[2], -1), f[3], toLong(f[4], -1));
                }
                default -> events.add(event(f, lineNo, where));
            }
        }
        if (meeting == null) {
            throw new JournalFormatException("в журнале нет строки MEETING");
        }
        return new ParsedJournal(meeting, events);
    }

    private static MeetingEvent event(String[] f, int lineNo, String where) throws JournalFormatException {
        LocalTime time = parseTime(f[0]);
        if (time == null || f.length < 2) {
            throw new JournalFormatException(where + "ожидается ЧЧ:ММ|СОБЫТИЕ|...");
        }
        long userId = toLong(field(f, 2), -1);
        EventFactory factory = FACTORIES.get(f[1]);
        if (factory == null) {
            return new MeetingEvent.Unknown(time, lineNo, userId, f[1]);
        }
        return factory.create(time, lineNo, userId, f);
    }

    private static MeetingEvent decision(LocalTime t, int n, long u, String[] f) {
        if (f.length < 7 || toLong(f[3], -1) < 0) {
            return new MeetingEvent.RecordDecision(t, n, u, null, "", 0, "");
        }
        return new MeetingEvent.RecordDecision(t, n, u, (int) toLong(f[3], -1), f[4], toLong(f[5], 0), f[6]);
    }

    private static LocalTime parseTime(String s) {
        if (!s.matches("\\d\\d:\\d\\d")) {
            return null;
        }
        try {
            return LocalTime.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String field(String[] f, int index) {
        return index < f.length ? f[index] : "";
    }

    private static long toLong(String s, long fallback) {
        return s.matches("\\d+") ? Long.parseLong(s) : fallback;
    }
}
