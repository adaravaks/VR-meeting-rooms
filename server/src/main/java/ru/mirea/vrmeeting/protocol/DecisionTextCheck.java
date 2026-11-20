package ru.mirea.vrmeeting.protocol;

import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;
import ru.mirea.vrmeeting.domain.Meeting;

/** У решения должна быть формулировка. */
public class DecisionTextCheck implements DecisionCheck {

    @Override
    public Optional<Issue> check(Decision decision, AgendaItem item, Meeting meeting) {
        if (decision.text().isEmpty()) {
            return Optional.of(Issue.error("В пункте «" + item.title() + "» есть решение без формулировки"));
        }
        return Optional.empty();
    }
}
