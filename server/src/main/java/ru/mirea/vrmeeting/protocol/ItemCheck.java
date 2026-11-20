package ru.mirea.vrmeeting.protocol;

import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.AgendaItem;
import ru.mirea.vrmeeting.domain.Decision;
import ru.mirea.vrmeeting.domain.Issue;

/** Правило проверки пункта повестки вместе с его решениями. */
public interface ItemCheck {

    Optional<Issue> check(AgendaItem item, List<Decision> decisions);
}
