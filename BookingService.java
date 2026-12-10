import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
public class BookingService implements AutoCloseable {
    private final Clock clock;
    private final Duration holdDuration;
    private final BookingStatistics statistics = new BookingStatistics();
    private final ConcurrentNavigableMap<Integer, Screening> screenings = new ConcurrentSkipListMap<>();
    private final AtomicInteger nextScreeningId = new AtomicInteger(1);
    private final ScheduledExecutorService scheduler;
    public BookingService(Clock clock, Duration holdDuration, Duration sweepPeriod) {
        if (holdDuration.isZero() || holdDuration.isNegative() || sweepPeriod.isZero() || sweepPeriod.isNegative()) {
            throw new IllegalArgumentException("Время удержания и период проверки должны быть положительными");
        }
        this.clock = clock;
        this.holdDuration = holdDuration;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "booking-expiry");
                thread.setDaemon(true);
                return thread;
            }
        });
        long period = Math.max(1, sweepPeriod.toMillis());
        scheduler.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                sweep();
            }
        }, period, period, TimeUnit.MILLISECONDS);
    }
    public int addScreening(String movie, int rows, int seatsPerRow) {
        Hall hall = new Hall(rows, seatsPerRow);
        int id = nextScreeningId.getAndIncrement();
        screenings.put(id, new Screening(id, movie, hall, clock, holdDuration, statistics));
        return id;
    }
    public List<Screening> getScreenings() {
        return new ArrayList<>(screenings.values());
    }
    public Screening getScreening(int screeningId) {
        Screening screening = screenings.get(screeningId);
        if (screening == null) {
            statistics.recordRejected(FailureReason.UNKNOWN_SCREENING);
            throw new BookingException(FailureReason.UNKNOWN_SCREENING, "Сеанс не найден: " + screeningId);
        }
        return screening;
    }
    public Booking reserve(int screeningId, String userId, int row, int firstSeat, int count) {
        return getScreening(screeningId).reserve(userId, row, firstSeat, count);
    }
    public Booking reserveAdjacent(int screeningId, String userId, int count) {
        return getScreening(screeningId).reserveAdjacent(userId, count);
    }
    public Booking confirm(String bookingId) {
        return screeningOf(bookingId).confirm(bookingId);
    }
    public Booking cancel(String bookingId) {
        return screeningOf(bookingId).cancel(bookingId);
    }
    public Booking getBooking(String bookingId) {
        return screeningOf(bookingId).getBooking(bookingId);
    }
    public BookingStatistics.Snapshot getStatistics() {
        return statistics.snapshot();
    }
    public int sweep() {
        int total = 0;
        for (Screening screening : screenings.values()) {
            try {
                total += screening.expireOverdue();
            } catch (RuntimeException e) {
                // фоновая проверка не должна останавливаться из-за сбоя в одном сеансе
            }
        }
        return total;
    }
    public List<String> checkConsistency() {
        List<String> problems = new ArrayList<>();
        long sold = 0;
        for (Screening screening : screenings.values()) {
            problems.addAll(screening.checkConsistency());
            sold += screening.countSeats(SeatStatus.SOLD);
        }
        long soldByStatistics = statistics.snapshot().getTicketsSold();
        if (sold != soldByStatistics) {
            problems.add("Проданных мест в залах " + sold + ", а в статистике " + soldByStatistics);
        }
        return problems;
    }
    @Override
    public void close() {
        scheduler.shutdownNow();
    }
    private Screening screeningOf(String bookingId) {
        int dash = bookingId == null ? -1 : bookingId.indexOf('-');
        if (dash > 0) {
            try {
                Screening screening = screenings.get(Integer.parseInt(bookingId.substring(0, dash)));
                if (screening != null) {
                    return screening;
                }
            } catch (NumberFormatException ignored) {
                // неверный формат — ниже будет сообщение «бронь не найдена»
            }
        }
        throw new BookingException(FailureReason.UNKNOWN_BOOKING, "Бронь не найдена: " + bookingId);
    }
}
