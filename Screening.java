import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
public class Screening {
    public static final int MAX_SEATS_PER_BOOKING = 10;
    private static final Pattern USER_ID = Pattern.compile("[\\p{L}\\p{N}_-]{1,32}");
    private final int id;
    private final String movie;
    private final Hall hall;
    private final Clock clock;
    private final Duration holdDuration;
    private final BookingStatistics statistics;
    private final ReentrantLock lock = new ReentrantLock();
    private final Map<String, Booking> bookings = new LinkedHashMap<>();
    private final Map<String, Booking> pending = new LinkedHashMap<>();
    private long sequence = 0;
    public Screening(int id, String movie, Hall hall, Clock clock, Duration holdDuration,
                     BookingStatistics statistics) {
        this.id = id;
        this.movie = movie;
        this.hall = hall;
        this.clock = clock;
        this.holdDuration = holdDuration;
        this.statistics = statistics;
    }
    public int getId() {
        return id;
    }
    public String getMovie() {
        return movie;
    }
    public int getRows() {
        return hall.getRows();
    }
    public int getSeatsPerRow() {
        return hall.getSeatsPerRow();
    }
    public Booking reserve(String userId, int row, int firstSeat, int count) {
        lock.lock();
        try {
            Instant now = clock.instant();
            expireLocked(now);
            validateUser(userId);
            validateCount(count);
            if (!hall.isInside(row, firstSeat, count)) {
                throw reject(FailureReason.INVALID_REQUEST, "Такие места не помещаются в зал ("
                        + hall.getRows() + " рядов по " + hall.getSeatsPerRow() + " мест): ряд " + row
                        + ", место " + firstSeat + ", мест " + count);
            }
            if (!hall.isFree(row, firstSeat, count)) {
                throw reject(FailureReason.SEATS_UNAVAILABLE, "Выбранные места уже заняты");
            }
            return createLocked(userId, row, firstSeat, count, now);
        } finally {
            lock.unlock();
        }
    }
    public Booking reserveAdjacent(String userId, int count) {
        lock.lock();
        try {
            Instant now = clock.instant();
            expireLocked(now);
            validateUser(userId);
            validateCount(count);
            int[] block = hall.findAdjacentFree(count);
            if (block == null) {
                throw reject(FailureReason.NO_ADJACENT_SEATS,
                        "Нет " + count + " свободных соседних мест в одном ряду");
            }
            return createLocked(userId, block[0], block[1], count, now);
        } finally {
            lock.unlock();
        }
    }
    public Booking confirm(String bookingId) {
        lock.lock();
        try {
            expireLocked(clock.instant());
            Booking booking = requireBooking(bookingId);
            requirePending(booking, "оплатить");
            pending.remove(booking.getId());
            booking.setStatus(BookingStatus.CONFIRMED);
            hall.set(booking.getRow(), booking.getFirstSeat(), booking.getSeatCount(), SeatStatus.SOLD);
            statistics.recordConfirmed(booking.getSeatCount());
            return booking;
        } finally {
            lock.unlock();
        }
    }
    public Booking cancel(String bookingId) {
        lock.lock();
        try {
            expireLocked(clock.instant());
            Booking booking = requireBooking(bookingId);
            requirePending(booking, "отменить");
            pending.remove(booking.getId());
            booking.setStatus(BookingStatus.CANCELLED);
            hall.set(booking.getRow(), booking.getFirstSeat(), booking.getSeatCount(), SeatStatus.FREE);
            statistics.recordCancelled();
            return booking;
        } finally {
            lock.unlock();
        }
    }
    public int expireOverdue() {
        lock.lock();
        try {
            return expireLocked(clock.instant());
        } finally {
            lock.unlock();
        }
    }
    public Booking getBooking(String bookingId) {
        lock.lock();
        try {
            expireLocked(clock.instant());
            return requireBooking(bookingId);
        } finally {
            lock.unlock();
        }
    }
    public List<Booking> getBookings() {
        lock.lock();
        try {
            expireLocked(clock.instant());
            return new ArrayList<>(bookings.values());
        } finally {
            lock.unlock();
        }
    }
    public SeatStatus[][] getSeatMap() {
        lock.lock();
        try {
            expireLocked(clock.instant());
            return hall.copyOfSeats();
        } finally {
            lock.unlock();
        }
    }
    public int countSeats(SeatStatus status) {
        lock.lock();
        try {
            expireLocked(clock.instant());
            return hall.count(status);
        } finally {
            lock.unlock();
        }
    }
    public List<String> checkConsistency() {
        lock.lock();
        try {
            expireLocked(clock.instant());
            List<String> problems = new ArrayList<>();
            SeatStatus[][] expected = new SeatStatus[hall.getRows()][hall.getSeatsPerRow()];
            for (SeatStatus[] row : expected) java.util.Arrays.fill(row, SeatStatus.FREE);
            for (Booking booking : bookings.values()) {
                SeatStatus target;
                if (booking.getStatus() == BookingStatus.CONFIRMED) {
                    target = SeatStatus.SOLD;
                } else if (booking.getStatus() == BookingStatus.PENDING) {
                    target = SeatStatus.RESERVED;
                } else {
                    continue;
                }
                for (int seat = booking.getFirstSeat(); seat <= booking.getLastSeat(); seat++) {
                    if (expected[booking.getRow() - 1][seat - 1] != SeatStatus.FREE) {
                        problems.add("Сеанс " + id + ": место ряд " + booking.getRow() + ", место " + seat
                                + " принадлежит нескольким броням (бронь " + booking.getId() + ")");
                    }
                    expected[booking.getRow() - 1][seat - 1] = target;
                }
            }
            for (int row = 1; row <= hall.getRows(); row++) {
                for (int seat = 1; seat <= hall.getSeatsPerRow(); seat++) {
                    if (hall.get(row, seat) != expected[row - 1][seat - 1]) {
                        problems.add("Сеанс " + id + ": ряд " + row + ", место " + seat + " в зале "
                                + hall.get(row, seat) + ", а по броням должно быть " + expected[row - 1][seat - 1]);
                    }
                }
            }
            if (pending.size() != countStatus(BookingStatus.PENDING)) {
                problems.add("Сеанс " + id + ": список ожидающих броней не совпадает с их состояниями");
            }
            return problems;
        } finally {
            lock.unlock();
        }
    }
    private Booking createLocked(String userId, int row, int firstSeat, int count, Instant now) {
        String bookingId = id + "-" + (++sequence);
        Booking booking = new Booking(bookingId, id, userId, row, firstSeat, count, now, now.plus(holdDuration));
        bookings.put(bookingId, booking);
        pending.put(bookingId, booking);
        hall.set(row, firstSeat, count, SeatStatus.RESERVED);
        statistics.recordReservation();
        return booking;
    }
    private int expireLocked(Instant now) {
        int expired = 0;
        Iterator<Booking> iterator = pending.values().iterator();
        while (iterator.hasNext()) {
            Booking booking = iterator.next();
            if (now.isBefore(booking.getExpiresAt())) {
                break;
            }
            iterator.remove();
            booking.setStatus(BookingStatus.EXPIRED);
            hall.set(booking.getRow(), booking.getFirstSeat(), booking.getSeatCount(), SeatStatus.FREE);
            statistics.recordExpired();
            expired++;
        }
        return expired;
    }

    private Booking requireBooking(String bookingId) {
        Booking booking = bookings.get(bookingId);
        if (booking == null) {
            throw new BookingException(FailureReason.UNKNOWN_BOOKING, "Бронь не найдена: " + bookingId);
        }
        return booking;
    }
    private void requirePending(Booking booking, String action) {
        switch (booking.getStatus()) {
            case PENDING:
                return;
            case EXPIRED:
                throw new BookingException(FailureReason.BOOKING_EXPIRED,
                        "Время брони " + booking.getId() + " истекло, места освобождены");
            case CONFIRMED:
                throw new BookingException(FailureReason.INVALID_STATE,
                        "Нельзя " + action + " бронь " + booking.getId() + ": она уже оплачена");
            default:
                throw new BookingException(FailureReason.INVALID_STATE,
                        "Нельзя " + action + " бронь " + booking.getId() + ": она уже отменена");
        }
    }
    private int countStatus(BookingStatus status) {
        int result = 0;
        for (Booking booking : bookings.values()) {
            if (booking.getStatus() == status) result++;
        }
        return result;
    }
    private void validateUser(String userId) {
        if (userId == null || !USER_ID.matcher(userId).matches()) {
            throw reject(FailureReason.INVALID_REQUEST,
                    "Имя пользователя: от 1 до 32 символов (буквы, цифры, «_», «-»)");
        }
    }
    private void validateCount(int count) {
        if (count < 1 || count > MAX_SEATS_PER_BOOKING) {
            throw reject(FailureReason.INVALID_REQUEST,
                    "Количество мест должно быть от 1 до " + MAX_SEATS_PER_BOOKING + ", указано: " + count);
        }
    }
    private BookingException reject(FailureReason reason, String message) {
        statistics.recordRejected(reason);
        return new BookingException(reason, message);
    }
}
