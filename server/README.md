# Серверный компонент (Java 17)

Объектно-ориентированная реализация логики совещания: те же три алгоритма, что и в
процедурной версии `core/` (рассадка, очередь на выступление, протокол), но данные и
правила, которые их меняют, собраны в классах. Кроме того, модуль хранит всё, что должно
остаться после встречи: сеансы подключения, занятые места, заявки на выступление и их
исходы, решения и протокол.

## Пакеты

| Пакет | Назначение |
|-------|------------|
| `domain`   | Сущности модели данных: `Meeting`, `Participation`, `ConnectionSession`, `SeatOccupation`, `Seat`, `SpeakRequest`, `AgendaItem`, `Decision`, `Protocol`, `User` |
| `room`     | Переговорная во время встречи: `MeetingRoom`, `SeatAllocator` с правилами `SeatRule`, `SpeakQueue` |
| `protocol` | Построение и вывод протокола: `ProtocolBuilder`, проверки `DecisionCheck` / `ItemCheck`, `AttendanceCalculator`, `ProtocolFormatter` |
| `journal`  | Чтение входного журнала: `JournalParser`, события `MeetingEvent` |
| `storage`  | Хранилище `MeetingRepository` и отчёт `ParticipantHistory` по сохранённым записям |
| `app`      | Демонстрационная программа `Main` |

## Сборка и запуск

Нужны JDK 17+ и Maven 3.8+ (или IntelliJ IDEA: «Open» → папка `server`, проект
распознаётся по `pom.xml`).

```
cd server
mvn test                      # 31 автоматическая проверка (JUnit 5)
mvn package
java -jar target/meeting-server-0.3.0.jar ../core/data/meeting_ok.txt
java -jar target/meeting-server-0.3.0.jar ../core/data/meeting_ok.txt --history 4
java -jar target/meeting-server-0.3.0.jar data/meeting_seats.txt --history 4
```

В консоли Windows перед запуском выполнить `chcp 65001`, чтобы кириллица выводилась
правильно.

Ключ `--history <id>` после протокола печатает сведения об участии одного человека,
собранные из сохранённых записей, а не из журнала.

## Новое событие журнала

```
ЧЧ:ММ|SEAT|id|номер места    участник сам выбирает свободное кресло
```

Место во главе стола закреплено за организатором, занятое место выбрать нельзя. После
разрыва связи участник возвращается на последнее выбранное место. Пример —
`data/meeting_seats.txt`.

Тест `JournalReplayTest` сверяет вывод Java-версии на журналах `core/data` с эталоном,
полученным от процедурной версии (`src/test/resources/expected`).
