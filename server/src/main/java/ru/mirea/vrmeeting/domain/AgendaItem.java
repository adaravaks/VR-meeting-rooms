package ru.mirea.vrmeeting.domain;

/**
 * Пункт повестки (сущность «Пункт повестки»). Докладчик хранится идентификатором
 * пользователя: повестку составляют до встречи, и докладчик может в неё не прийти.
 */
public record AgendaItem(int id, int order, String title, long speakerUserId) {
}
