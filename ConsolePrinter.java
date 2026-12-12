import java.io.PrintStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

public final class ConsolePrinter {
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private ConsolePrinter() {
    }

    /**
     * Печатает список сеансов.
     *
     * @param screenings сеансы
     * @param out        поток вывода
     */
    public static void printScreenings(List<Screening> screenings, PrintStream out) {
        for (Screening s : screenings) {
            out.println("Сеанс " + s.getId() + ": " + s.getMovie() + " (" + s.getRows() + " рядов по "
                    + s.getSeatsPerRow() + " мест)");
        }
    }

    public static void printHall(Screening screening, SeatStatus[][] map, PrintStream out) {
        out.println("Сеанс " + screening.getId() + ": " + screening.getMovie());
        StringBuilder header = new StringBuilder("Ряд\\Место ");
        for (int seat = 1; seat <= screening.getSeatsPerRow(); seat++) {
            header.append(String.format("%3d", seat));
        }
        out.println(header);
        int free = 0;
        for (int row = 1; row <= map.length; row++) {
            StringBuilder line = new StringBuilder(String.format("%-10d ", row));
            for (SeatStatus status : map[row - 1]) {
                line.append("  ").append(symbol(status));
                if (status == SeatStatus.FREE) free++;
            }
            out.println(line);
        }
        out.println(". — свободно   R — в брони (ждёт оплаты)   X — продано.   Свободных мест: " + free);
    }

    public static void printBooking(Booking booking, PrintStream out) {
        String seats = booking.getSeatCount() == 1
                ? "место " + booking.getFirstSeat()
                : "места " + booking.getFirstSeat() + "–" + booking.getLastSeat();
        String line = "Бронь " + booking.getId() + ": " + booking.getUserId() + ", сеанс " + booking.getScreeningId()
                + ", ряд " + booking.getRow() + ", " + seats + " — " + status(booking.getStatus());
        if (booking.getStatus() == BookingStatus.PENDING) {
            line += " (оплатить до " + TIME.format(booking.getExpiresAt()) + ")";
        }
        out.println(line);
    }

    public static void printBookings(List<Booking> bookings, PrintStream out) {
        if (bookings.isEmpty()) {
            out.println("Броней нет");
            return;
        }
        for (Booking booking : bookings) {
            printBooking(booking, out);
        }
    }

    public static void printStatistics(BookingStatistics.Snapshot s, PrintStream out) {
        out.println("Попыток бронирования:        " + s.getAttempts());
        out.println("  места удержаны:            " + s.getReservations());
        out.println("  отказов:                   " + s.getRejected());
        for (Map.Entry<FailureReason, Long> entry : s.getRejectedByReason().entrySet()) {
            out.println("    " + entry.getKey().getDescription() + ": " + entry.getValue());
        }
        out.println("Исход удержанных броней:");
        out.println("  оплачено:                  " + s.getConfirmed() + " (билетов: " + s.getTicketsSold() + ")");
        out.println("  отменено пользователем:    " + s.getCancelled());
        out.println("  отменено автоматически:    " + s.getExpired());
        out.println("Успешных бронирований:       " + s.getSuccessful());
        out.println("Неуспешных бронирований:     " + s.getUnsuccessful() + " (отказы + отмены + истёкшие)");
        out.println(String.format("Доля оплаты среди удержанных: %.1f%%", s.getConversionRate() * 100));
    }

    public static void printSimulation(Simulation.Result result, PrintStream out) {
        out.println("Симуляция: " + result.getUsers() + " пользователей × " + result.getAttemptsPerUser()
                + " попыток, зал на " + result.getCapacity() + " мест");
        out.println(String.format("Время работы: %d мс (%.0f попыток/с)", result.getElapsedMillis(),
                result.getAttemptsPerSecond()));
        printStatistics(result.getStatistics(), out);
        if (result.getProblems().isEmpty()) {
            out.println("Проверка согласованности: двойных продаж нет, расхождений нет");
        } else {
            out.println("ОШИБКИ согласованности:");
            for (String problem : result.getProblems()) out.println("  " + problem);
        }
    }

    private static char symbol(SeatStatus status) {
        switch (status) {
            case SOLD:
                return 'X';
            case RESERVED:
                return 'R';
            default:
                return '.';
        }
    }

    private static String status(BookingStatus status) {
        switch (status) {
            case PENDING:
                return "ждёт оплаты";
            case CONFIRMED:
                return "оплачена";
            case CANCELLED:
                return "отменена";
            default:
                return "истекла (отменена автоматически)";
        }
    }
}
