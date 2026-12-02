package ru.mirea.vrmeeting.storage;

import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.Meeting;

/**
 * Хранилище совещаний. Код обработки встречи зависит от интерфейса, а не от
 * конкретной СУБД: для автоматических проверок — память, в сервере — SQLite.
 */
public interface MeetingRepository {

    /** Сохранить совещание со всеми связанными записями (новые добавляются, изменённые обновляются). */
    void save(Meeting meeting);

    Optional<Meeting> findById(long id);

    Optional<Meeting> findByInviteCode(String code);

    List<Meeting> findByParticipant(long userId);

    /** Краткие сведения о совещаниях для списка, новые сверху. */
    List<MeetingSummary> listMeetings();

    /** Идентификатор для нового совещания. */
    long nextMeetingId();
}
