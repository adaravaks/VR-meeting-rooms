package ru.mirea.vrmeeting.storage;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ru.mirea.vrmeeting.domain.User;

/** Справочник сотрудников в таблице app_user. */
public class SqliteUserRepository implements UserRepository {
    private final Database db;

    public SqliteUserRepository(Database db) {
        this.db = db;
    }

    @Override
    public synchronized User create(String fullName, String email) {
        String sql = "INSERT INTO app_user (full_name, email) VALUES (?, ?) RETURNING id";
        try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
            ps.setString(1, fullName.trim());
            ps.setString(2, email == null || email.isBlank() ? null : email.trim());
            try (ResultSet keys = ps.executeQuery()) {
                keys.next();
                return new User(keys.getLong(1), fullName.trim(), email == null || email.isBlank() ? null : email.trim());
            }
        } catch (SQLException e) {
            throw new StorageException("сотрудник не добавлен: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized Optional<User> findById(long id) {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT id, full_name, email FROM app_user WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new StorageException("ошибка чтения сотрудника", e);
        }
    }

    @Override
    public synchronized List<User> findAll() {
        List<User> users = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT id, full_name, email FROM app_user ORDER BY full_name");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                users.add(map(rs));
            }
            return users;
        } catch (SQLException e) {
            throw new StorageException("ошибка чтения справочника сотрудников", e);
        }
    }

    private static User map(ResultSet rs) throws SQLException {
        return new User(rs.getLong("id"), rs.getString("full_name"), rs.getString("email"));
    }
}
