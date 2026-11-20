package ru.mirea.vrmeeting.protocol;

import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;
import ru.mirea.vrmeeting.domain.Meeting;

/** Срок исполнения указан и не раньше даты совещания. */
public class DeadlineCheck implements DecisionCheck {

    @Override
    public Optional<Issue> check(Decision decision, AgendaItem item, Meeting meeting) {
        if (decision.deadline() == null) {
            return Optional.of(Issue.error(
                    DecisionCheck.label(decision) + ": срок не указан или указан неверно"));
        }
        if (decision.deadline().isBefore(meeting.date())) {
            return Optional.of(Issue.error(
                    DecisionCheck.label(decision) + ": срок раньше даты совещания"));
        }
        return Optional.empty();
    }
}
