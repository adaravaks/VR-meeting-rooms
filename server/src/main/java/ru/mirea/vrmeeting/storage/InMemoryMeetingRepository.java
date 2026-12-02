package ru.mirea.vrmeeting.storage;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.Meeting;

/** Хранилище в памяти — для демонстрации разбора журналов и автоматических проверок. */
public class InMemoryMeetingRepository implements MeetingRepository {
    private final Map<Long, Meeting> meetings = new LinkedHashMap<>();

    @Override
    public void save(Meeting meeting) {
        meetings.put(meeting.id(), meeting);
    }

    @Override
    public Optional<Meeting> findById(long id) {
        return Optional.ofNullable(meetings.get(id));
    }

    @Override
    public Optional<Meeting> findByInviteCode(String code) {
        return meetings.values().stream().filter(m -> code.equals(m.inviteCode())).findFirst();
    }

    @Override
    public List<Meeting> findByParticipant(long userId) {
        return meetings.values().stream()
                .filter(m -> m.participationOf(userId).isPresent())
                .toList();
    }

    @Override
    public List<MeetingSummary> listMeetings() {
        return meetings.values().stream()
                .sorted(Comparator.comparingLong(Meeting::id).reversed())
                .map(m -> new MeetingSummary(m.id(), m.topic(), m.date(), m.inviteCode(), m.status(),
                        m.participations().size()))
                .toList();
    }

    @Override
    public long nextMeetingId() {
        return meetings.keySet().stream().mapToLong(Long::longValue).max().orElse(0) + 1;
    }
}
