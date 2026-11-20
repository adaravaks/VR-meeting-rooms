package ru.mirea.vrmeeting.domain;

/** Место за столом виртуальной переговорной (сущность «Место»). */
public record Seat(int number, Side side, int rowFromScreen, boolean organizerOnly) {

    /** Сторона стола относительно экрана. */
    public enum Side {
        HEAD, LEFT, RIGHT
    }

    public String describe() {
        if (side == Side.HEAD) {
            return "место " + number + ", во главе стола";
        }
        String sideText = side == Side.LEFT ? "слева" : "справа";
        return "место " + number + ", " + sideText + ", " + rowFromScreen + "-е от экрана";
    }
}
