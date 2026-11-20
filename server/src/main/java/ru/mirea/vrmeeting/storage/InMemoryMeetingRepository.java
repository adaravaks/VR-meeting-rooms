package ru.mirea.vrmeeting.storage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.Meeting;

/** Хранилище в памяти — для демонстрации и автоматических проверок. */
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
    public List<Meeting> findByParticipant(long userId) {
        return meetings.values().stream()
                .filter(m -> m.participationOf(userId).isPresent())
                .toList();
    }
}
