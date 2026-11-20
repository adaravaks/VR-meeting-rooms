package ru.mirea.vrmeeting.protocol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;
import ru.mirea.vrmeeting.domain.Meeting;
import ru.mirea.vrmeeting.domain.Protocol;

/**
 * Формирование черновика протокола (алгоритм 3, шаги 1–4). Набор проверок передаётся
 * в конструкторе, поэтому новое правило добавляется без изменения этого класса.
 */
public class ProtocolBuilder {
    private final AttendanceCalculator attendance;
    private final List<DecisionCheck> decisionChecks;
    private final List<ItemCheck> itemChecks;

    public ProtocolBuilder(AttendanceCalculator attendance, List<DecisionCheck> decisionChecks,
                           List<ItemCheck> itemChecks) {
        this.attendance = attendance;
        this.decisionChecks = List.copyOf(decisionChecks);
        this.itemChecks = List.copyOf(itemChecks);
    }

    public static ProtocolBuilder standard() {
        return new ProtocolBuilder(new AttendanceCalculator(50),
                List.of(new DecisionTextCheck(), new ResponsibleIsParticipantCheck(),
                        new DeadlineCheck()),
                List.of(new ItemsWithoutDecisionCheck()));
    }

    public Protocol build(Meeting meeting) {
        LinkedHashMap<AgendaItem, List<Decision>> byItem = new LinkedHashMap<>();
        for (AgendaItem item : meeting.agendaInOrder()) {
            byItem.put(item, new ArrayList<>());
        }
        List<Issue> issues = new ArrayList<>();
        for (Decision decision : meeting.decisions()) {
            Optional<AgendaItem> item = meeting.agendaItem(decision.agendaItemId());
            if (item.isEmpty()) {
                issues.add(Issue.error(DecisionCheck.label(decision)
                        + " относится к несуществующему пункту повестки"));
                continue;
            }
            for (DecisionCheck check : decisionChecks) {
                check.check(decision, item.get(), meeting).ifPresent(issues::add);
            }
            byItem.get(item.get()).add(decision);
        }
        byItem.forEach((item, decisions) -> {
            for (ItemCheck check : itemChecks) {
                check.check(item, decisions).ifPresent(issues::add);
            }
        });
        return new Protocol(attendance.calculate(meeting), byItem, issues);
    }
}
