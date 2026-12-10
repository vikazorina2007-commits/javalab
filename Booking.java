import java.time.Instant;
public final class Booking {
    private final String id;
    private final int screeningId;
    private final String userId;
    private final int row;
    private final int firstSeat;
    private final int seatCount;
    private final Instant createdAt;
    private final Instant expiresAt;
    private volatile BookingStatus status = BookingStatus.PENDING;

    /**
     * @param id          идентификатор брони
     * @param screeningId номер сеанса
     * @param userId      пользователь
     * @param row         номер ряда (с 1)
     * @param firstSeat   номер первого места (с 1)
     * @param seatCount   количество мест подряд
     * @param createdAt   момент создания
     * @param expiresAt   момент, после которого неоплаченная бронь отменяется
     */
    Booking(String id, int screeningId, String userId, int row, int firstSeat, int seatCount,
            Instant createdAt, Instant expiresAt) {
        this.id = id;
        this.screeningId = screeningId;
        this.userId = userId;
        this.row = row;
        this.firstSeat = firstSeat;
        this.seatCount = seatCount;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }
    public String getId() {
        return id;
    }
    public int getScreeningId() {
        return screeningId;
    }
    public String getUserId() {
        return userId;
    }
    public int getRow() {
        return row;
    }
    public int getFirstSeat() {
        return firstSeat;
    }
    public int getLastSeat() {
        return firstSeat + seatCount - 1;
    }
    public int getSeatCount() {
        return seatCount;
    }
    public Instant getCreatedAt() {
        return createdAt;
    }
    public Instant getExpiresAt() {
        return expiresAt;
    }
    public BookingStatus getStatus() {
        return status;
    }
    void setStatus(BookingStatus status) {
        this.status = status;
    }
}
