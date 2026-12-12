import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class BookingTests {
    private static int checks = 0;
    private static int failed = 0;
    private static final class TestClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-20T10:00:00Z"));

        void advance(Duration duration) {
            now.set(now.get().plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    public static void main(String[] args) throws Exception {
        reservationRules();
        invalidRequests();
        adjacentSearch();
        paymentAndCancel();
        expirationWithTestClock();
        statistics();
        automaticCancellationInBackground();
        racingForOneSeat();
        racingForOverlappingBlocks();
        randomStress();
        simulationIsConsistent();
        consoleSurvivesBadInput();
        System.out.println("Проверок: " + checks + ", провалено: " + failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(boolean condition, String name) {
        checks++;
        if (!condition) {
            failed++;
            System.out.println("ПРОВАЛ: " + name);
        }
    }

    private static void expect(FailureReason reason, Runnable action, String name) {
        try {
            action.run();
            check(false, "ожидалась ошибка: " + name);
        } catch (BookingException e) {
            check(e.getReason() == reason, name + ": причина " + e.getReason() + ", ожидалась " + reason);
        } catch (Exception e) {
            check(false, "посторонее исключение " + e + " в " + name);
        }
    }

    private static BookingService service(TestClock clock, int rows, int seats) {
        BookingService s = new BookingService(clock, Duration.ofMinutes(5), Duration.ofHours(1));
        s.addScreening("Тест", rows, seats);
        return s;
    }

    private static void reservationRules() {
        final BookingService s = service(new TestClock(), 5, 10);
        try {
            Booking a = s.reserve(1, "alice", 2, 3, 3);
            check(a.getStatus() == BookingStatus.PENDING, "бронь ждёт оплаты");
            check(a.getRow() == 2 && a.getFirstSeat() == 3 && a.getLastSeat() == 5, "границы брони");
            check(s.getScreening(1).countSeats(SeatStatus.RESERVED) == 3, "три места удерживаются");
            expect(FailureReason.SEATS_UNAVAILABLE, new Runnable() {
                public void run() { s.reserve(1, "bob", 2, 5, 2); }
            }, "пересечение с чужой бронью");
            check(s.getScreening(1).countSeats(SeatStatus.RESERVED) == 3, "отказ ничего не меняет");
            Booking b = s.reserve(1, "bob", 2, 6, 2);
            check(b.getFirstSeat() == 6, "соседние места подряд разрешены");
            Booking c = s.reserve(1, "carol", 3, 3, 3);
            check(c.getRow() == 3, "другой ряд свободен");
            check(s.reserve(1, "dan", 5, 1, 10).getSeatCount() == 10, "целый ряд");
        } finally {
            s.close();
        }
    }

    private static void invalidRequests() {
        final BookingService s = service(new TestClock(), 5, 10);
        try {
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 0, 1, 1); } }, "ряд 0");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 6, 1, 1); } }, "ряд за залом");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", -3, 1, 1); } }, "отрицательный ряд");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 1, 0, 1); } }, "место 0");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 1, 11, 1); } }, "место за рядом");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 1, 9, 3); } }, "блок выходит за ряд");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 1, 1, 0); } }, "0 мест");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 1, 1, -2); } }, "отрицательное число мест");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 1, 1, 11); } }, "больше максимума");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE); } }, "огромные числа");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a", 1, Integer.MAX_VALUE, 2); } }, "переполнение при сложении");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "", 1, 1, 1); } }, "пустое имя");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, null, 1, 1, 1); } }, "имя null");
            expect(FailureReason.INVALID_REQUEST, new Runnable() { public void run() { s.reserve(1, "a b;", 1, 1, 1); } }, "недопустимые символы в имени");
            expect(FailureReason.UNKNOWN_SCREENING, new Runnable() { public void run() { s.reserve(9, "a", 1, 1, 1); } }, "нет сеанса");
            expect(FailureReason.UNKNOWN_BOOKING, new Runnable() { public void run() { s.confirm("zzz"); } }, "мусор вместо брони");
            expect(FailureReason.UNKNOWN_BOOKING, new Runnable() { public void run() { s.confirm("1-99"); } }, "нет такой брони");
            expect(FailureReason.UNKNOWN_BOOKING, new Runnable() { public void run() { s.confirm("9-1"); } }, "бронь несуществующего сеанса");
            expect(FailureReason.UNKNOWN_BOOKING, new Runnable() { public void run() { s.confirm(null); } }, "null вместо брони");
            expect(FailureReason.UNKNOWN_BOOKING, new Runnable() { public void run() { s.cancel("-"); } }, "дефис вместо брони");
            check(s.getScreening(1).countSeats(SeatStatus.FREE) == 50, "ошибочные запросы ничего не заняли");
            check(s.checkConsistency().isEmpty(), "согласованность после ошибок");
            boolean rejected = false;
            try {
                new Hall(0, 5);
            } catch (IllegalArgumentException e) {
                rejected = true;
            }
            check(rejected, "зал нулевого размера отклоняется");
        } finally {
            s.close();
        }
    }

    private static void adjacentSearch() {
        final BookingService s = service(new TestClock(), 2, 6);
        try {
            s.reserve(1, "a", 1, 3, 1);
            Booking b = s.reserveAdjacent(1, "b", 3);
            check(b.getRow() == 1 && b.getFirstSeat() == 4, "первый подходящий блок в ряду 1");
            Booking c = s.reserveAdjacent(1, "c", 3);
            check(c.getRow() == 2 && c.getFirstSeat() == 1, "дальше ряд 2");
            s.reserveAdjacent(1, "d", 3);
            expect(FailureReason.NO_ADJACENT_SEATS, new Runnable() { public void run() { s.reserveAdjacent(1, "e", 3); } }, "соседних мест нет");
            check(s.reserveAdjacent(1, "f", 2).getFirstSeat() == 1, "блок из 2 мест ещё есть");
            expect(FailureReason.NO_ADJACENT_SEATS, new Runnable() { public void run() { s.reserveAdjacent(1, "g", 7); } }, "больше длины ряда");
        } finally {
            s.close();
        }
    }

    private static void paymentAndCancel() {
        final BookingService s = service(new TestClock(), 3, 6);
        try {
            final Booking a = s.reserve(1, "alice", 1, 1, 2);
            s.confirm(a.getId());
            check(a.getStatus() == BookingStatus.CONFIRMED, "оплачена");
            check(s.getScreening(1).countSeats(SeatStatus.SOLD) == 2, "места проданы");
            expect(FailureReason.INVALID_STATE, new Runnable() { public void run() { s.confirm(a.getId()); } }, "повторная оплата");
            expect(FailureReason.INVALID_STATE, new Runnable() { public void run() { s.cancel(a.getId()); } }, "отмена оплаченной");
            expect(FailureReason.SEATS_UNAVAILABLE, new Runnable() { public void run() { s.reserve(1, "bob", 1, 2, 1); } }, "проданное место не забронировать");
            final Booking b = s.reserve(1, "bob", 2, 1, 2);
            s.cancel(b.getId());
            check(b.getStatus() == BookingStatus.CANCELLED, "отменена");
            check(s.getScreening(1).countSeats(SeatStatus.RESERVED) == 0, "места освобождены");
            expect(FailureReason.INVALID_STATE, new Runnable() { public void run() { s.confirm(b.getId()); } }, "оплата отменённой");
            check(s.reserve(1, "carol", 2, 1, 2).getRow() == 2, "освобождённые места можно забронировать снова");
            check(s.checkConsistency().isEmpty(), "согласованность");
        } finally {
            s.close();
        }
    }

    private static void expirationWithTestClock() {
        TestClock clock = new TestClock();
        final BookingService s = service(clock, 3, 6);
        try {
            final Booking a = s.reserve(1, "alice", 1, 1, 3);
            clock.advance(Duration.ofMinutes(4));
            check(a.getStatus() == BookingStatus.PENDING, "до истечения бронь жива");
            expect(FailureReason.SEATS_UNAVAILABLE, new Runnable() { public void run() { s.reserve(1, "bob", 1, 2, 1); } }, "места удерживаются");
            clock.advance(Duration.ofMinutes(1)); 
            expect(FailureReason.BOOKING_EXPIRED, new Runnable() { public void run() { s.confirm(a.getId()); } }, "оплата после истечения");
            check(a.getStatus() == BookingStatus.EXPIRED, "статус EXPIRED");
            check(s.getScreening(1).countSeats(SeatStatus.FREE) == 18, "места свободны");
            check(s.reserve(1, "bob", 1, 1, 3).getUserId().equals("bob"), "освободившиеся места купил другой");

            Booking late = s.reserve(1, "carol", 2, 1, 1);
            clock.advance(Duration.ofMinutes(10));
            check(s.sweep() == 2, "sweep отменяет все просроченные (bob и carol)");
            check(late.getStatus() == BookingStatus.EXPIRED, "carol истекла");

            Booking fresh = s.reserve(1, "dan", 3, 1, 1);
            clock.advance(Duration.ofMinutes(2));
            s.confirm(fresh.getId());
            clock.advance(Duration.ofHours(5));
            s.sweep();
            check(fresh.getStatus() == BookingStatus.CONFIRMED, "оплаченная бронь не истекает");
            check(s.checkConsistency().isEmpty(), "согласованность");
        } finally {
            s.close();
        }
    }

    private static void statistics() {
        TestClock clock = new TestClock();
        final BookingService s = service(clock, 3, 6);
        try {
            Booking paid = s.reserve(1, "a", 1, 1, 2);
            Booking cancelled = s.reserve(1, "b", 2, 1, 1);
            s.reserve(1, "c", 3, 1, 1); 
            try { s.reserve(1, "d", 1, 1, 1); } catch (BookingException ignored) { }
            try { s.reserve(1, "d", 9, 9, 1); } catch (BookingException ignored) { }
            try { s.reserve(7, "d", 1, 1, 1); } catch (BookingException ignored) { }
            s.confirm(paid.getId());
            s.cancel(cancelled.getId());
            clock.advance(Duration.ofMinutes(6));
            s.sweep();
            BookingStatistics.Snapshot st = s.getStatistics();
            check(st.getReservations() == 3, "удержаний 3");
            check(st.getRejected() == 3, "отказов 3");
            check(st.getRejectedByReason().get(FailureReason.SEATS_UNAVAILABLE) == 1, "отказ: места заняты");
            check(st.getRejectedByReason().get(FailureReason.INVALID_REQUEST) == 1, "отказ: некорректный запрос");
            check(st.getRejectedByReason().get(FailureReason.UNKNOWN_SCREENING) == 1, "отказ: нет сеанса");
            check(st.getAttempts() == 6, "попыток 6");
            check(st.getConfirmed() == 1 && st.getTicketsSold() == 2, "оплачено 1, билетов 2");
            check(st.getCancelled() == 1, "отменено пользователем 1");
            check(st.getExpired() == 1, "истекло 1");
            check(st.getSuccessful() == 1 && st.getUnsuccessful() == 5, "успешных 1, неуспешных 5");
            check(Math.abs(st.getConversionRate() - 1.0 / 3) < 1e-9, "доля оплаты");
        } finally {
            s.close();
        }
    }

    private static void automaticCancellationInBackground() throws Exception {
        BookingService s = new BookingService(Clock.systemUTC(), Duration.ofMillis(100), Duration.ofMillis(20));
        try {
            s.addScreening("Тест", 2, 5);
            Booking b = s.reserve(1, "alice", 1, 1, 3);
            check(b.getStatus() == BookingStatus.PENDING, "сначала ждёт оплаты");
            Thread.sleep(500);
            check(b.getStatus() == BookingStatus.EXPIRED, "фоновый поток отменил неоплаченную бронь");
            check(s.getStatistics().getExpired() == 1, "автоотмена учтена в статистике");
        } finally {
            s.close();
        }
    }

    private static void racingForOneSeat() throws Exception {
        for (int round = 0; round < 50; round++) {
            final BookingService s = new BookingService(Clock.systemUTC(), Duration.ofMinutes(5), Duration.ofHours(1));
            try {
                s.addScreening("Гонка", 1, 1);
                final int threads = 64;
                ExecutorService pool = Executors.newFixedThreadPool(threads);
                final CountDownLatch ready = new CountDownLatch(threads);
                final CountDownLatch go = new CountDownLatch(1);
                final AtomicInteger wins = new AtomicInteger();
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    final String user = "u" + i;
                    futures.add(pool.submit(new Callable<Void>() {
                        public Void call() throws Exception {
                            ready.countDown();
                            go.await();
                            try {
                                Booking b = s.reserve(1, user, 1, 1, 1);
                                s.confirm(b.getId());
                                wins.incrementAndGet();
                            } catch (BookingException ignored) {
                            }
                            return null;
                        }
                    }));
                }
                ready.await();
                go.countDown();
                for (Future<?> f : futures) f.get();
                pool.shutdown();
                if (wins.get() != 1) {
                    check(false, "раунд " + round + ": место купили " + wins.get() + " раз");
                    return;
                }
                BookingStatistics.Snapshot st = s.getStatistics();
                if (st.getTicketsSold() != 1 || st.getReservations() != 1 || st.getRejected() != threads - 1) {
                    check(false, "раунд " + round + ": неверная статистика");
                    return;
                }
            } finally {
                s.close();
            }
        }
        check(true, "50 раундов гонки за одно место: ровно один покупатель");
    }

    private static void racingForOverlappingBlocks() throws Exception {
        final BookingService s = new BookingService(Clock.systemUTC(), Duration.ofMinutes(5), Duration.ofHours(1));
        try {
            s.addScreening("Гонка", 1, 40);
            final int threads = 32;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            final CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int seed = t;
                futures.add(pool.submit(new Callable<Void>() {
                    public Void call() throws Exception {
                        Random random = new Random(seed);
                        go.await();
                        for (int i = 0; i < 200; i++) {
                            try {
                                s.reserve(1, "u" + seed, 1, 1 + random.nextInt(40), 1 + random.nextInt(5));
                            } catch (BookingException ignored) {
                            }
                        }
                        return null;
                    }
                }));
            }
            go.countDown();
            for (Future<?> f : futures) f.get();
            pool.shutdown();
            check(s.checkConsistency().isEmpty(), "пересекающиеся блоки: " + s.checkConsistency());
            int reserved = s.getScreening(1).countSeats(SeatStatus.RESERVED);
            int sum = 0;
            for (Booking b : s.getScreening(1).getBookings()) sum += b.getSeatCount();
            check(reserved == sum, "число удерживаемых мест равно сумме мест в бронях");
            check(reserved <= 40, "не больше мест, чем в зале");
        } finally {
            s.close();
        }
    }

    private static void randomStress() throws Exception {
        final BookingService s = new BookingService(Clock.systemUTC(), Duration.ofMillis(30), Duration.ofMillis(5));
        try {
            s.addScreening("Нагрузка 1", 6, 12);
            s.addScreening("Нагрузка 2", 4, 8);
            final int threads = 24;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            final CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int seed = t;
                futures.add(pool.submit(new Callable<Void>() {
                    public Void call() throws Exception {
                        Random random = new Random(seed);
                        go.await();
                        for (int i = 0; i < 400; i++) {
                            int screening = 1 + random.nextInt(2);
                            try {
                                Booking b = random.nextBoolean()
                                        ? s.reserve(screening, "u" + seed, 1 + random.nextInt(6), 1 + random.nextInt(12), 1 + random.nextInt(4))
                                        : s.reserveAdjacent(screening, "u" + seed, 1 + random.nextInt(4));
                                int action = random.nextInt(3);
                                if (action == 0) s.confirm(b.getId());
                                else if (action == 1) s.cancel(b.getId());
                            } catch (BookingException ignored) {
                            }
                        }
                        return null;
                    }
                }));
            }
            go.countDown();
            for (Future<?> f : futures) f.get();
            pool.shutdown();
            Thread.sleep(200);
            s.sweep();
            List<String> problems = s.checkConsistency();
            check(problems.isEmpty(), "нагрузка: " + problems);
            check(s.getScreening(1).countSeats(SeatStatus.RESERVED) == 0
                    && s.getScreening(2).countSeats(SeatStatus.RESERVED) == 0, "нагрузка: все неоплаченные брони отменились");
            BookingStatistics.Snapshot st = s.getStatistics();
            check(st.getReservations() == st.getConfirmed() + st.getCancelled() + st.getExpired(),
                    "нагрузка: каждая удержанная бронь имеет ровно один исход");
        } finally {
            s.close();
        }
    }

    private static void simulationIsConsistent() throws Exception {
        Simulation.Result r = Simulation.run(30, 100, 8, 12, 50, 7);
        check(r.getProblems().isEmpty(), "симуляция: " + r.getProblems());
        check(r.getStatistics().getTicketsSold() <= r.getCapacity(), "симуляция: билетов не больше, чем мест");
        check(r.getStatistics().getAttempts() == 3000, "симуляция: учтены все попытки");
        boolean rejected = false;
        try {
            Simulation.run(0, 1, 1, 1, 100, 1);
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        check(rejected, "симуляция: нулевое число пользователей отклоняется");
    }

    private static String session(String input) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        BookingService s = new BookingService(Clock.systemUTC(), Duration.ofSeconds(30), Duration.ofSeconds(1));
        try {
            s.addScreening("Тест", 4, 6);
            Main.run(s, 30, new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), new PrintStream(buffer, true, "UTF-8"));
        } finally {
            s.close();
        }
        return buffer.toString("UTF-8");
    }

    private static void consoleSurvivesBadInput() throws Exception {
        String text = session("BOOK 1 alice 2 2 2\nBOOK 1 alice a b c\nBOOK 1 alice -1 -1 -1\nBOOK 1 alice 99999999999 1 1\nBOOK 1 alice 99 1 1\n"
                + "BOOK\nBOOK 1\nBOOKANY 1 bob x\nBOOKANY 1 bob 0\nPAY\nPAY 1-1\nPAY 1-1\nPAY abc\nCANCEL 5-5\nSHOW x\nSHOW 9\n"
                + "SIMULATE\nSIMULATE a b\nSIMULATE 0 0\nSIMULATE -5 10\nSIMULATE 1000 1\nпривет мир\n\n   \nHELP\nSTATS\nBOOKINGS 1\nSCREENINGS\nexit\n");
        check(!text.contains("Exception") && !text.contains("Внутренняя ошибка"), "консоль: нет исключений и стек-трейсов");
        check(text.contains("Параметр «ряд» должен быть целым числом"), "консоль: понятная ошибка про буквы");
        check(text.contains("Количество мест должно быть от 1 до 10, указано: -1"), "консоль: ошибка про отрицательное количество мест");
        check(text.contains("не помещаются в зал"), "консоль: ошибка про места вне зала");
        check(text.contains("оплачена"), "консоль: оплата работает");
        check(text.contains("уже оплачена"), "консоль: повторная оплата отклонена");
        check(text.contains("Неизвестная команда"), "консоль: неизвестная команда");

        String eof = session("SCREENINGS\n");
        check(!eof.contains("Exception"), "консоль: конец ввода без EXIT не падает");
    }
}
