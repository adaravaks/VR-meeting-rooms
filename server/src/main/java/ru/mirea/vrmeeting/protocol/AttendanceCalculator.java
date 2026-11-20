package ru.mirea.vrmeeting.protocol;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import ru.mirea.vrmeeting.domain.AttendanceRecord;
import ru.mirea.vrmeeting.domain.ConnectionSession;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;

/**
 * Шаг 1 алгоритма 3: время присутствия без двойного учёта пересекающихся сеансов.
 * Сеансы уже сгруппированы по участию, поэтому общая сортировка по участнику не нужна.
 */
public class AttendanceCalculator {
    private final int presencePercent;

    public AttendanceCalculator(int presencePercent) {
        this.presencePercent = presencePercent;
    }

    public List<AttendanceRecord> calculate(Meeting meeting) {
        LocalTime start = meeting.effectiveStart();
        LocalTime end = meeting.effectiveEnd();
        long duration = meeting.durationMinutes();
        List<AttendanceRecord> result = new ArrayList<>();
        for (Participation p : meeting.participations()) {
            long minutes = mergedMinutes(p, start, end);
            AttendanceRecord.Status status;
            if (minutes * 100 >= (long) presencePercent * duration) {
                status = AttendanceRecord.Status.PRESENT;
            } else if (minutes > 0) {
                status = AttendanceRecord.Status.PARTIAL;
            } else {
                status = AttendanceRecord.Status.ABSENT;
            }
            result.add(new AttendanceRecord(p, minutes, status));
        }
        return result;
    }

    private static long mergedMinutes(Participation p, LocalTime start, LocalTime end) {
        List<int[]> intervals = new ArrayList<>();
        for (ConnectionSession s : p.sessions()) {
            int from = Math.max(toMinutes(s.joinedAt()), toMinutes(start));
            int to = s.leftAt() == null ? toMinutes(end) : Math.min(toMinutes(s.leftAt()), toMinutes(end));
            if (to > from) {
                intervals.add(new int[] {from, to});
            }
        }
        intervals.sort(Comparator.comparingInt(a -> a[0]));
        long sum = 0;
        int curStart = -1;
        int curEnd = -1;
        for (int[] iv : intervals) {
            if (curStart >= 0 && iv[0] <= curEnd) {
                curEnd = Math.max(curEnd, iv[1]);     // сеансы пересекаются — объединяем
            } else {
                if (curStart >= 0) {
                    sum += curEnd - curStart;
                }
                curStart = iv[0];
                curEnd = iv[1];
            }
        }
        if (curStart >= 0) {
            sum += curEnd - curStart;
        }
        return sum;
    }

    private static int toMinutes(LocalTime t) {
        return t.getHour() * 60 + t.getMinute();
    }
}
