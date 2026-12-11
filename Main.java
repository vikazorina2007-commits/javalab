import java.io.InputStream;
import java.io.PrintStream;
import java.time.Clock;
import java.time.Duration;
import java.util.Scanner;
public class Main {
    private static final int DEFAULT_HOLD_SECONDS = 60;
    public static void main(String[] args) {
        int holdSeconds = DEFAULT_HOLD_SECONDS;
        if (args.length > 0) {
            try {
                holdSeconds = Integer.parseInt(args[0]);
                if (holdSeconds < 1 || holdSeconds > 3600) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                System.out.println("Время удержания брони должно быть целым числом секунд от 1 до 3600");
                return;
            }
        }
        BookingService service = new BookingService(Clock.systemDefaultZone(), Duration.ofSeconds(holdSeconds),
                Duration.ofMillis(500));
        try {
            service.addScreening("Интерстеллар", 8, 12);
            service.addScreening("Начало", 6, 10);
            run(service, holdSeconds, System.in, System.out);
        } finally {
            service.close();
        }
    }
    public static void run(BookingService service, int holdSeconds, InputStream in, PrintStream out) {
        out.println("Система бронирования билетов. Неоплаченная бронь отменяется через " + holdSeconds + " с.");
        out.println("HELP — список команд, EXIT — выход");
        Scanner scanner = new Scanner(in);
        while (true) {
            out.print("> ");
            out.flush();
            if (!scanner.hasNextLine()) {
                out.println();
                break;
            }
            String line = scanner.nextLine().trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] words = line.split("\\s+");
            String command = words[0].toUpperCase();
            if (command.equals("EXIT") || command.equals("QUIT")) {
                break;
            }
            try {
                execute(service, command, words, out);
            } catch (BookingException e) {
                out.println("Ошибка: " + e.getMessage());
            } catch (IllegalArgumentException e) {
                out.println("Ошибка: " + e.getMessage());
            } catch (Exception e) {
                out.println("Внутренняя ошибка: " + e);
            }
        }
    }
    private static void execute(BookingService service, String command, String[] w, PrintStream out)
            throws InterruptedException {
        switch (command) {
            case "HELP":
                printHelp(out);
                break;
            case "SCREENINGS":
                ConsolePrinter.printScreenings(service.getScreenings(), out);
                break;
            case "SHOW": {
                requireArgs(w, 2, "SHOW <сеанс>");
                Screening screening = service.getScreening(parseInt(w[1], "сеанс"));
                ConsolePrinter.printHall(screening, screening.getSeatMap(), out);
                break;
            }
            case "BOOK": {
                requireArgs(w, 6, "BOOK <сеанс> <имя> <ряд> <место> <количество>");
                Booking booking = service.reserve(parseInt(w[1], "сеанс"), w[2], parseInt(w[3], "ряд"),
                        parseInt(w[4], "место"), parseInt(w[5], "количество"));
                ConsolePrinter.printBooking(booking, out);
                out.println("Оплатите командой PAY " + booking.getId());
                break;
            }
            case "BOOKANY": {
                requireArgs(w, 4, "BOOKANY <сеанс> <имя> <количество>");
                Booking booking = service.reserveAdjacent(parseInt(w[1], "сеанс"), w[2], parseInt(w[3], "количество"));
                ConsolePrinter.printBooking(booking, out);
                out.println("Оплатите командой PAY " + booking.getId());
                break;
            }
            case "PAY":
                requireArgs(w, 2, "PAY <бронь>");
                ConsolePrinter.printBooking(service.confirm(w[1]), out);
                break;
            case "CANCEL":
                requireArgs(w, 2, "CANCEL <бронь>");
                ConsolePrinter.printBooking(service.cancel(w[1]), out);
                break;
            case "BOOKINGS": {
                requireArgs(w, 2, "BOOKINGS <сеанс>");
                ConsolePrinter.printBookings(service.getScreening(parseInt(w[1], "сеанс")).getBookings(), out);
                break;
            }
            case "STATS":
                ConsolePrinter.printStatistics(service.getStatistics(), out);
                break;
            case "SIMULATE": {
                if (w.length < 3 || w.length > 4) {
                    throw new IllegalArgumentException("Формат: SIMULATE <пользователей> <попыток> [время брони, мс]");
                }
                int users = parseInt(w[1], "пользователей");
                int attempts = parseInt(w[2], "попыток");
                int hold = w.length == 4 ? parseInt(w[3], "время брони") : 200;
                out.println("Идёт симуляция...");
                ConsolePrinter.printSimulation(Simulation.run(users, attempts, 10, 12, hold, 42), out);
                break;
            }
            default:
                out.println("Неизвестная команда: " + w[0] + ". Введите HELP.");
        }
    }
    private static void requireArgs(String[] words, int expected, String usage) {
        if (words.length != expected) {
            throw new IllegalArgumentException("Формат: " + usage);
        }
    }
    private static int parseInt(String text, String name) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Параметр «" + name + "» должен быть целым числом, получено: " + text);
        }
    }
    private static void printHelp(PrintStream out) {
        out.println("SCREENINGS                                    список сеансов");
        out.println("SHOW <сеанс>                                  схема зала");
        out.println("BOOK <сеанс> <имя> <ряд> <место> <кол-во>     забронировать соседние места в ряду");
        out.println("BOOKANY <сеанс> <имя> <кол-во>                забронировать первые свободные соседние места");
        out.println("PAY <бронь>                                   оплатить бронь (например, PAY 1-1)");
        out.println("CANCEL <бронь>                                отменить неоплаченную бронь");
        out.println("BOOKINGS <сеанс>                              список броней сеанса");
        out.println("STATS                                         статистика бронирований");
        out.println("SIMULATE <польз.> <попыток> [бронь, мс]       многопоточная симуляция покупателей");
        out.println("EXIT                                          выход");
    }
}
