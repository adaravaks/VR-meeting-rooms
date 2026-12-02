package ru.mirea.vrmeeting.domain;

/** Сотрудник организации (сущность «Пользователь»); e-mail в журнале не передаётся и может быть null. */
public record User(long id, String fullName, String email) {

    public User(long id, String fullName) {
        this(id, fullName, null);
    }
}
