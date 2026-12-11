import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
public final class Simulation {
    private static final double PAY_PROBABILITY = 0.6;
    private static final double CANCEL_PROBABILITY = 0.15;
    private static final double ADJACENT_PROBABILITY = 0.3;
    private static final int MAX_SEATS_PER_REQUEST = 4;
    private Simulation() {
    }
    public static final class Result {
        private final int users;
        private final int attemptsPerUser;
        private final long elapsedMillis;
        private final BookingStatistics.Snapshot statistics;
        private final List<String> problems;
        private final int capacity;
        Result(int users, int attemptsPerUser, long elapsedMillis, BookingStatistics.Snapshot statistics,
               List<String> problems, int capacity) {
            this.users = users;
            this.attemptsPerUser = attemptsPerUser;
            this.elapsedMillis = elapsedMillis;
            this.statistics = statistics;
            this.problems = problems;
            this.capacity = capacity;
        }
        public int getUsers() {
            return users;
        }
        public int getAttemptsPerUser() {
            return attemptsPerUser;
        }
        public long getElapsedMillis() {
            return elapsedMillis;
        }
        public BookingStatistics.Snapshot getStatistics() {
            return statistics;
        }
        public List<String> getProblems() {
            return problems;
        }
        public int getCapacity() {
            return capacity;
        }
        public double getAttemptsPerSecond() {
            return elapsedMillis == 0 ? 0 : statistics.getAttempts() * 1000.0 / elapsedMillis;
        }
    }
    public static Result run(int users, int attemptsPerUser, int rows, int seatsPerRow, long holdMillis, long seed)
            throws InterruptedException {
        if (users < 1 || users > 500) throw new IllegalArgumentException("Пользователей: от 1 до 500");
        if (attemptsPerUser < 1 || attemptsPerUser > 10000) throw new IllegalArgumentException("Попыток: от 1 до 10000");
        if (holdMillis < 10 || holdMillis > 60000) throw new IllegalArgumentException("Время брони: от 10 до 60000 мс");
        long sweepMillis = Math.max(5, holdMillis / 4);
        BookingService service = new BookingService(Clock.systemUTC(), Duration.ofMillis(holdMillis),
                Duration.ofMillis(sweepMillis));
        try {
            final int screeningId = service.addScreening("Симуляция", rows, seatsPerRow);
            final BookingService shared = service;
            final long hold = holdMillis;
            final int attempts = attemptsPerUser;
            final int hallRows = rows;
            final int hallSeats = seatsPerRow;
            ExecutorService pool = Executors.newFixedThreadPool(users);
            final CountDownLatch start = new CountDownLatch(1);
            for (int u = 0; u < users; u++) {
                final String user = "user" + u;
                final Random random = new Random(seed + u);
                pool.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            start.await();
                            for (int i = 0; i < attempts; i++) {
                                attempt(shared, screeningId, user, random, hallRows, hallSeats, hold);
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
            }
            long begin = System.nanoTime();
            start.countDown();
            pool.shutdown();
            pool.awaitTermination(10, TimeUnit.MINUTES);
            long elapsed = (System.nanoTime() - begin) / 1_000_000;
            // ждём, пока брони, которые никто не оплатил, отменятся по таймеру
            Thread.sleep(holdMillis + 3 * sweepMillis);
            service.sweep();
            List<String> problems = service.checkConsistency();
            if (service.getScreening(screeningId).countSeats(SeatStatus.RESERVED) != 0) {
                problems.add("После автоотмены остались неотменённые брони");
            }
            return new Result(users, attemptsPerUser, elapsed, service.getStatistics(), problems, rows * seatsPerRow);
        } finally {
            service.close();
        }
    }
    private static void attempt(BookingService service, int screeningId, String user, Random random,
                                int rows, int seatsPerRow, long holdMillis) throws InterruptedException {
        int count = 1 + random.nextInt(MAX_SEATS_PER_REQUEST);
        Booking booking;
        try {
            if (random.nextDouble() < ADJACENT_PROBABILITY) {
                booking = service.reserveAdjacent(screeningId, user, count);
            } else {
                booking = service.reserve(screeningId, user, 1 + random.nextInt(rows), 1 + random.nextInt(seatsPerRow), count);
            }
        } catch (BookingException e) {
            return; // отказ уже учтён в статистике
        }
        double choice = random.nextDouble();
        try {
            if (choice < PAY_PROBABILITY) {
                Thread.sleep(random.nextInt((int) Math.max(1, holdMillis / 4)));
                service.confirm(booking.getId());
            } else if (choice < PAY_PROBABILITY + CANCEL_PROBABILITY) {
                service.cancel(booking.getId());
            }
            // иначе пользователь «ушёл» — бронь отменится автоматически
        } catch (BookingException e) {
            // например, бронь успела истечь — это нормальный исход
        }
    }
}
