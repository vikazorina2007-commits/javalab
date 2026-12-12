public enum FailureReason {
    INVALID_REQUEST("некорректный запрос"),
    SEATS_UNAVAILABLE("места заняты"),
    NO_ADJACENT_SEATS("нет свободных соседних мест"),
    UNKNOWN_SCREENING("сеанс не найден"),
    UNKNOWN_BOOKING("бронь не найдена"),
    BOOKING_EXPIRED("время брони истекло"),
    INVALID_STATE("недопустимое состояние брони");

    private final String description;

    FailureReason(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
