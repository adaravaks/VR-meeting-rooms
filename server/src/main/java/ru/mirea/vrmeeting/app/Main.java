package ru.mirea.vrmeeting.app;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import ru.mirea.vrmeeting.journal.JournalFormatException;
import ru.mirea.vrmeeting.journal.JournalParser;
import ru.mirea.vrmeeting.journal.MeetingEvent;
import ru.mirea.vrmeeting.journal.ParsedJournal;
import ru.mirea.vrmeeting.protocol.ProtocolFormatter;
import ru.mirea.vrmeeting.room.MeetingRoom;
import ru.mirea.vrmeeting.storage.InMemoryMeetingRepository;
import ru.mirea.vrmeeting.storage.MeetingRepository;
import ru.mirea.vrmeeting.storage.ParticipantHistory;

/**
 * Демонстрация: воспроизводит журнал совещания, печатает ход встречи и протокол,
 * а с ключом --history — сохранённые сведения об участии одного человека.
 *
 * <p>Воспроизведение журнала: {@code java -jar meeting-server.jar <журнал> [--history <id>]}.
 * Сервер совещаний: {@code java -jar meeting-server.jar serve [--port 8080] [--https]} (см. {@link Server}).
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("serve")) {
            Server.run(args);
            return;
        }
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        PrintStream err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
        String path = args.length > 0 ? args[0] : "../core/data/meeting_ok.txt";
        long historyUser = args.length > 2 && args[1].equals("--history") ? Long.parseLong(args[2]) : -1;
        try {
            ParsedJournal journal = new JournalParser().parse(Path.of(path));
            out.print(replay(path, journal, historyUser));
        } catch (IOException e) {
            err.println("Ошибка чтения журнала: не удалось открыть файл " + path);
            System.exit(1);
        } catch (JournalFormatException e) {
            err.println("Ошибка чтения журнала: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Воспроизвести журнал и вернуть текст отчёта (тот же, что у процедурной версии). */
    public static String replay(String path, ParsedJournal journal, long historyUser) {
        StringBuilder out = new StringBuilder();
        out.append("Журнал: ").append(path).append('\n');
        out.append("Участников: ").append(journal.meeting().participations().size())
                .append(", пунктов повестки: ").append(journal.meeting().agenda().size())
                .append(", событий: ").append(journal.events().size()).append("\n\n");

        MeetingRoom room = MeetingRoom.standard(journal.meeting());
        for (MeetingEvent event : journal.events()) {
            room.dispatch(event);
        }
        out.append("ХОД СОВЕЩАНИЯ\n");
        room.narrative().forEach(line -> out.append("  ").append(line).append('\n'));
        out.append('\n');
        room.meeting().protocol().ifPresentOrElse(
                p -> out.append(new ProtocolFormatter().format(p, room.meeting())),
                () -> out.append("Протокол не сформирован: в журнале нет события END.\n"));

        if (historyUser >= 0) {
            MeetingRepository repository = new InMemoryMeetingRepository();
            repository.save(room.meeting());
            out.append('\n').append(new ParticipantHistory(repository)
                    .describe(room.meeting().id(), historyUser)
                    .orElse("Участник " + historyUser + " в совещании не найден.\n"));
        }
        return out.toString();
    }
}
