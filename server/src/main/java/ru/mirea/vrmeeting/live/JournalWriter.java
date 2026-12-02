package ru.mirea.vrmeeting.live;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.journal.MeetingEvent;

/**
 * Запись журнала совещания во время встречи — в том же формате, что читают процедурная
 * программа (core) и JournalParser. Журнал — входные данные: по нему встречу можно
 * воспроизвести и сверить протокол, а сохраняемые сведения находятся в базе данных.
 */
public final class JournalWriter {
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final Path path;
    private int lines;

    private JournalWriter(Path path, int lines) {
        this.path = path;
        this.lines = lines;
    }

    /** Открыть журнал совещания; новый журнал начинается с заголовка. */
    public static JournalWriter open(Path path, Meeting m) {
        try {
            Files.createDirectories(path.getParent());
            if (Files.exists(path)) {
                return new JournalWriter(path, Files.readAllLines(path, StandardCharsets.UTF_8).size());
            }
            List<String> header = header(m);
            Files.write(path, header, StandardCharsets.UTF_8);
            return new JournalWriter(path, header.size());
        } catch (IOException e) {
            throw new UncheckedIOException("не удалось открыть журнал " + path, e);
        }
    }

    static List<String> header(Meeting m) {
        List<String> h = new ArrayList<>();
        h.add("# Журнал записан сервером совещаний во время встречи");
        h.add(String.join("|", "MEETING", m.topic(), m.date().toString(), m.plannedStart().format(HM),
                m.plannedEnd().format(HM)));
        for (Participation p : m.participations()) {
            h.add(String.join("|", "PARTICIPANT", String.valueOf(p.user().id()), p.name(), p.role().code()));
        }
        for (AgendaItem item : m.agendaInOrder()) {
            h.add(String.join("|", "AGENDA", String.valueOf(item.id()), String.valueOf(item.order()), item.title(),
                    String.valueOf(item.speakerUserId())));
        }
        return h;
    }

    /** Номер строки, которую получит следующее событие. */
    public synchronized int nextLine() {
        return lines + 1;
    }

    public synchronized void append(MeetingEvent e) {
        try {
            Files.writeString(path, format(e) + "\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
            lines++;
        } catch (IOException ex) {
            throw new UncheckedIOException("не удалось дописать журнал " + path, ex);
        }
    }

    public static String format(MeetingEvent e) {
        String head = time(e.time()) + "|";
        String id = String.valueOf(e.userId());
        if (e instanceof MeetingEvent.Join) {
            return head + "JOIN|" + id;
        } else if (e instanceof MeetingEvent.Leave) {
            return head + "LEAVE|" + id;
        } else if (e instanceof MeetingEvent.RaiseHand) {
            return head + "RAISE|" + id;
        } else if (e instanceof MeetingEvent.LowerHand) {
            return head + "LOWER|" + id;
        } else if (e instanceof MeetingEvent.GiveFloor) {
            return head + "FLOOR|" + id;
        } else if (e instanceof MeetingEvent.ChooseSeat s) {
            return head + "SEAT|" + id + "|" + s.seatNumber();
        } else if (e instanceof MeetingEvent.RecordDecision d) {
            return head + String.join("|", "DECISION", id, String.valueOf(d.itemId()), d.text(),
                    String.valueOf(d.responsibleId()), d.deadline());
        } else if (e instanceof MeetingEvent.End) {
            return head + "END|" + id;
        } else if (e instanceof MeetingEvent.Approve) {
            return head + "APPROVE|" + id;
        } else if (e instanceof MeetingEvent.Unknown u) {
            return head + u.type() + "|" + id;
        }
        throw new IllegalArgumentException("неизвестное событие " + e);
    }

    private static String time(LocalTime t) {
        return t.format(HM);
    }

    public Path path() {
        return path;
    }
}
