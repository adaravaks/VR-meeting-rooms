package ru.mirea.vrmeeting.protocol;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.AttendanceRecord;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Protocol;
import ru.mirea.vrmeeting.domain.Role;

/** Текст протокола для вывода и рассылки участникам. */
public class ProtocolFormatter {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    public String format(Protocol p, Meeting m) {
        StringBuilder out = new StringBuilder();
        out.append("ПРОТОКОЛ СОВЕЩАНИЯ\n");
        out.append("Тема: ").append(m.topic()).append('\n');
        out.append("Дата: ").append(m.date().format(DATE)).append(", время: ").append(time(m.actualStart()))
                .append('–').append(time(m.actualEnd())).append('\n');
        out.append("Статус: ").append(p.status() == Protocol.Status.APPROVED ? "утверждён" : "черновик")
                .append("\n\n");

        appendAttendance(out, p.attendance(), AttendanceRecord.Status.PRESENT, "Присутствовали:");
        appendAttendance(out, p.attendance(), AttendanceRecord.Status.PARTIAL, "Присутствовали частично:");
        appendAttendance(out, p.attendance(), AttendanceRecord.Status.ABSENT, "Отсутствовали:");

        out.append("\nПовестка и решения:\n");
        int num = 0;
        for (var entry : p.decisionsByItem().entrySet()) {
            AgendaItem item = entry.getKey();
            num++;
            out.append("  ").append(num).append(". ").append(item.title());
            if (item.speakerUserId() != 0) {
                out.append(" (докладчик: ").append(m.nameOf(item.speakerUserId())).append(')');
            }
            out.append('\n');
            if (entry.getValue().isEmpty()) {
                out.append("     Решение не зафиксировано.\n");
            }
            int dn = 0;
            for (Decision d : entry.getValue()) {
                out.append("     ").append(num).append('.').append(++dn).append(". ").append(d.text()).append('\n');
                out.append("          Ответственный: ").append(m.nameOf(d.responsibleUserId()))
                        .append("; срок: ").append(deadline(d)).append('\n');
            }
        }

        if (!p.issues().isEmpty()) {
            out.append("\nЗамечания к протоколу:\n");
            for (Issue issue : p.issues()) {
                out.append("  [").append(issue.severity().title()).append("] ").append(issue.text()).append('\n');
            }
        }

        String secretary = m.withRole(Role.SECRETARY).map(Participation::name)
                .orElse("не назначен (функции выполнял организатор)");
        out.append("\nСекретарь: ").append(secretary).append('\n');
        out.append("Утвердил: ").append(p.status() == Protocol.Status.APPROVED
                ? p.approvedBy().name() : "— (протокол не утверждён)").append('\n');
        return out.toString();
    }

    private static void appendAttendance(StringBuilder out, List<AttendanceRecord> records,
                                         AttendanceRecord.Status status, String title) {
        int n = 0;
        StringBuilder block = new StringBuilder();
        for (AttendanceRecord r : records) {
            if (r.status() != status) {
                continue;
            }
            Participation who = r.participation();
            block.append("  ").append(++n).append(". ").append(who.name())
                    .append(" (").append(who.role().title()).append(')');
            if (status != AttendanceRecord.Status.ABSENT) {
                block.append(" — ").append(r.minutes()).append(" мин");
            }
            block.append('\n');
        }
        if (n > 0) {
            out.append(title).append('\n').append(block);
        }
    }

    static String time(LocalTime t) {
        return t == null ? "--:--" : String.format("%02d:%02d", t.getHour(), t.getMinute());
    }

    /** Неверный срок выводится как введён (ГГГГ-ММ-ДД переставляется в ДД.ММ.ГГГГ). */
    private static String deadline(Decision d) {
        if (d.deadline() != null) {
            return d.deadline().format(DATE);
        }
        String raw = d.deadlineText() == null ? "" : d.deadlineText();
        return raw.length() == 10 ? raw.substring(8, 10) + "." + raw.substring(5, 7) + "." + raw.substring(0, 4) : raw;
    }
}
