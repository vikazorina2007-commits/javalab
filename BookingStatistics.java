import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
public class BookingStatistics {
    private long reservations;
    private long confirmed;
    private long ticketsSold;
    private long cancelled;
    private long expired;
    private final Map<FailureReason, Long> rejected = new EnumMap<>(FailureReason.class);
    public synchronized void recordReservation() {
        reservations++;
    }
    public synchronized void recordRejected(FailureReason reason) {
        Long current = rejected.get(reason);
        rejected.put(reason, current == null ? 1L : current + 1);
    }
    public synchronized void recordConfirmed(int seats) {
        confirmed++;
        ticketsSold += seats;
    }
    public synchronized void recordCancelled() {
        cancelled++;
    }
    public synchronized void recordExpired() {
        expired++;
    }
    public synchronized Snapshot snapshot() {
        return new Snapshot(reservations, confirmed, ticketsSold, cancelled, expired, new EnumMap<>(rejected));
    }
    public static final class Snapshot {
        private final long reservations;
        private final long confirmed;
        private final long ticketsSold;
        private final long cancelled;
        private final long expired;
        private final Map<FailureReason, Long> rejected;
        Snapshot(long reservations, long confirmed, long ticketsSold, long cancelled, long expired,
                 Map<FailureReason, Long> rejected) {
            this.reservations = reservations;
            this.confirmed = confirmed;
            this.ticketsSold = ticketsSold;
            this.cancelled = cancelled;
            this.expired = expired;
            this.rejected = Collections.unmodifiableMap(rejected);
        }
        public long getReservations() {
            return reservations;
        }
        public long getConfirmed() {
            return confirmed;
        }
        public long getTicketsSold() {
            return ticketsSold;
        }
        public long getCancelled() {
            return cancelled;
        }
        public long getExpired() {
            return expired;
        }
        public Map<FailureReason, Long> getRejectedByReason() {
            return rejected;
        }
        public long getRejected() {
            long total = 0;
            for (long value : rejected.values()) total += value;
            return total;
        }
        public long getAttempts() {
            return reservations + getRejected();
        }
        public long getSuccessful() {
            return confirmed;
        }
        public long getUnsuccessful() {
            return getRejected() + cancelled + expired;
        }
        public double getConversionRate() {
            return reservations == 0 ? 0.0 : (double) confirmed / reservations;
        }
    }
}
