package ru.mirea.vrmeeting.storage;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.AttendanceRecord;
import ru.mirea.vrmeeting.domain.ConnectionSession;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.SeatOccupation;
import ru.mirea.vrmeeting.domain.SpeakRequest;

/**
 * Сведения об участии одного человека в одной встрече, собранные из сохранённых
 * записей (а не из входного журнала): сеансы, занятые места, заявки, решения.
 */
public class ParticipantHistory {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final MeetingRepository repository;

    public ParticipantHistory(MeetingRepository repository) {
        this.repository = repository;
    }

    public Optional<String> describe(long meetingId, long userId) {
        return repository.findById(meetingId)
                .flatMap(m -> m.participationOf(userId).map(p -> describe(m, p)));
    }

    private static String describe(Meeting m, Participation p) {
        StringBuilder out = new StringBuilder();
        out.append("УЧАСТИЕ В СОВЕЩАНИИ: ").append(p.name()).append(" (").append(p.role().title()).append(")\n");
        out.append("Совещание: ").append(m.topic()).append(", ").append(m.date().format(DATE)).append("\n\n");

        out.append("Сеансы подключения:\n");
        int n = 0;
        for (ConnectionSession s : p.sessions()) {
            out.append("  ").append(++n).append(". ").append(t(s.joinedAt())).append('–').append(t(s.leftAt()))
                    .append(" (").append(s.minutes()).append(" мин)\n");
            for (SeatOccupation o : s.occupations()) {
                out.append("       ").append(o.seat().describe()).append(": ").append(t(o.from())).append('–')
                        .append(t(o.to())).append(", ").append(o.reason().title()).append('\n');
            }
        }
        if (n == 0) {
            out.append("  нет\n");
        }

        out.append("Заявки на выступление:\n");
        n = 0;
        for (SpeakRequest r : p.speakRequests()) {
            out.append("  ").append(++n).append(". подана ").append(t(r.raisedAt())).append(" — ")
                    .append(r.outcome().title());
            if (r.closedAt() != null) {
                out.append(' ').append(t(r.closedAt()));
            }
            if (r.grantedBy() != null) {
                out.append(" (").append(r.grantedBy().name()).append(')');
            }
            out.append('\n');
        }
        if (n == 0) {
            out.append("  нет\n");
        }

        out.append("Докладчик по пунктам:\n");
        n = 0;
        for (AgendaItem item : m.agendaInOrder()) {
            if (item.speakerUserId() == p.user().id()) {
                out.append("  ").append(++n).append(". ").append(item.title()).append('\n');
            }
        }
        if (n == 0) {
            out.append("  нет\n");
        }

        out.append("Ответственный по решениям:\n");
        n = 0;
        for (Decision d : m.decisions()) {
            if (d.responsibleUserId() == p.user().id()) {
                out.append("  ").append(++n).append(". «").append(d.text()).append("», срок ")
                        .append(d.deadline() == null ? d.deadlineText() : d.deadline().format(DATE)).append('\n');
            }
        }
        if (n == 0) {
            out.append("  нет\n");
        }

        m.protocol().flatMap(pr -> attendanceOf(pr.attendance(), p)).ifPresent(a -> out
                .append("Присутствие по протоколу: ").append(a.minutes()).append(" мин из ")
                .append(m.durationMinutes()).append(", ").append(a.status().title()).append('\n'));
        return out.toString();
    }

    private static Optional<AttendanceRecord> attendanceOf(List<AttendanceRecord> records, Participation p) {
        return records.stream().filter(r -> r.participation() == p).findFirst();
    }

    private static String t(LocalTime time) {
        return time == null ? "…" : String.format("%02d:%02d", time.getHour(), time.getMinute());
    }
}
