package ru.mirea.vrmeeting.protocol;

import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;

/** Пункт без решения — предупреждение: вопрос могли просто принять к сведению. */
public class ItemsWithoutDecisionCheck implements ItemCheck {

    @Override
    public Optional<Issue> check(AgendaItem item, List<Decision> decisions) {
        if (decisions.isEmpty()) {
            return Optional.of(Issue.warning("По пункту «" + item.title() + "» решение не зафиксировано"));
        }
        return Optional.empty();
    }
}
