package ru.mirea.vrmeeting;

import java.time.LocalDate;
import java.time.LocalTime;

import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Participation;
import ru.mirea.vrmeeting.domain.Role;
import ru.mirea.vrmeeting.domain.User;

/** Общие данные для тестов. */
public final class Fixtures {

    private Fixtures() {
    }

    public static LocalTime t(String hhmm) {
        return LocalTime.parse(hhmm);
    }

    public static Meeting meeting() {
        return new Meeting(1, "Тестовое совещание", LocalDate.of(2026, 10, 20), t("10:00"), t("11:00"));
    }

    public static Participation add(Meeting m, long id, Role role) {
        return m.addParticipant(new User(id, "Участник " + id), role);
    }
}
