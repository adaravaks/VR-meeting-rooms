package ru.mirea.vrmeeting.storage;

import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.Meeting;

/**
 * Хранилище совещаний. Код обработки встречи зависит от интерфейса, а не от
 * конкретной базы: в учебной версии — память, в сервисе — PostgreSQL.
 */
public interface MeetingRepository {

    void save(Meeting meeting);

    Optional<Meeting> findById(long id);

    List<Meeting> findByParticipant(long userId);
}
