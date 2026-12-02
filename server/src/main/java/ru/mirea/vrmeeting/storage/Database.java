package ru.mirea.vrmeeting.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

import ru.mirea.vrmeeting.domain.RoomLayout;
import ru.mirea.vrmeeting.domain.Seat;

/**
 * Подключение к SQLite. При открытии включает проверку внешних ключей, создаёт таблицы по
 * сценарию db/schema.sql (если их ещё нет) и заполняет справочник мест по расстановке
 * переговорной.
 */
public final class Database implements AutoCloseable {
    private final Connection connection;

    private Database(Connection connection) {
        this.connection = connection;
    }

    /** path — файл базы данных или ":memory:" для базы в памяти. */
    public static Database open(String path) {
        try {
            Connection c = DriverManager.getConnection("jdbc:sqlite:" + path);
            try (Statement s = c.createStatement()) {
                s.execute("PRAGMA foreign_keys = ON");
            }
            Database db = new Database(c);
            db.createSchema();
            db.fillSeats(RoomLayout.standard(8));
            return db;
        } catch (SQLException e) {
            throw new StorageException("не удалось открыть базу данных " + path, e);
        }
    }

    private void createSchema() throws SQLException {
        String script;
        try (InputStream in = Database.class.getResourceAsStream("/db/schema.sql")) {
            if (in == null) {
                throw new IllegalStateException("в ресурсах нет db/schema.sql");
            }
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        StringBuilder clean = new StringBuilder();
        for (String line : script.split("\n")) {
            int comment = line.indexOf("--");
            clean.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        try (Statement s = connection.createStatement()) {
            for (String sql : clean.toString().split(";")) {
                if (!sql.isBlank()) {
                    s.execute(sql);
                }
            }
        }
    }

    private void fillSeats(RoomLayout layout) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT OR IGNORE INTO seat (number, side, row_from_screen, organizer_only) VALUES (?, ?, ?, ?)")) {
            for (Seat seat : layout.seats()) {
                ps.setInt(1, seat.number());
                ps.setString(2, seat.side().name());
                ps.setInt(3, seat.rowFromScreen());
                ps.setInt(4, seat.organizerOnly() ? 1 : 0);
                ps.executeUpdate();
            }
        }
    }

    public Connection connection() {
        return connection;
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new StorageException("ошибка при закрытии базы данных", e);
        }
    }
}
