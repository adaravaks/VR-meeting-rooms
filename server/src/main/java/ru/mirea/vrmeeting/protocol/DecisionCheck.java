package ru.mirea.vrmeeting.protocol;

import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;
import ru.mirea.vrmeeting.domain.Meeting;

/** Правило проверки одного решения перед включением в протокол. */
public interface DecisionCheck {

    Optional<Issue> check(Decision decision, AgendaItem item, Meeting meeting);

    static String label(Decision decision) {
        return "Решение «" + decision.text() + "»";
    }
}
