package ru.mirea.vrmeeting.storage;

import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.User;

/** Справочник сотрудников, из которых организатор составляет список участников. */
public interface UserRepository {

    User create(String fullName, String email);

    Optional<User> findById(long id);

    List<User> findAll();
}
