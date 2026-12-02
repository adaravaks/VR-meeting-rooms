package ru.mirea.vrmeeting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import ru.mirea.vrmeeting.domain.User;
import ru.mirea.vrmeeting.web.Json;

@DisplayName("Обмен данными с браузером: чтение и запись JSON")
class JsonTest {

    @Test
    @DisplayName("запись и обратное чтение дают те же значения, кириллица и спецсимволы экранируются")
    void roundTrip() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("topic", "Выпуск «1.5»\n\"срочно\"");
        m.put("seat", 5.0);          // числа читаются как double
        m.put("x", -1.35);
        m.put("vr", true);
        m.put("speaker", null);
        m.put("queue", List.of(3.0, 4.0));
        String text = Json.write(m);
        assertEquals(m, Json.parse(text));
    }

    @Test
    @DisplayName("записи Java (record) выводятся объектами")
    void records() {
        assertEquals("{\"id\":1,\"fullName\":\"Смирнова А.В.\",\"email\":null}",
                Json.write(new User(1, "Смирнова А.В.", null)));
    }

    @ParameterizedTest(name = "[{index}] «{0}»")
    @ValueSource(strings = {"", "{", "{\"a\":}", "[1,2", "{\"a\":1} лишнее", "\"не закрыта", "[1]"})
    @DisplayName("некорректное тело запроса отклоняется")
    void rejectsBadInput(String text) {
        assertThrows(IllegalArgumentException.class, () -> Json.parseObject(text));
    }
}
