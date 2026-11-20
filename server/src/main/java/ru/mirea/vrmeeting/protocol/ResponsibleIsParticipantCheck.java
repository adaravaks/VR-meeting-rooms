package ru.mirea.vrmeeting.protocol;

import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;
import ru.mirea.vrmeeting.domain.Meeting;

/** Ответственным за решение может быть только участник совещания. */
public class ResponsibleIsParticipantCheck implements DecisionCheck {

    @Override
    public Optional<Issue> check(Decision decision, AgendaItem item, Meeting meeting) {
        if (meeting.participationOf(decision.responsibleUserId()).isEmpty()) {
            return Optional.of(Issue.error(
                    DecisionCheck.label(decision) + ": ответственный не является участником совещания"));
        }
        return Optional.empty();
    }
}
