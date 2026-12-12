public class Hall {
    private final int rows;
    private final int seatsPerRow;
    private final SeatStatus[][] seats;

    public Hall(int rows, int seatsPerRow) {
        if (rows < 1 || rows > 100 || seatsPerRow < 1 || seatsPerRow > 100) {
            throw new IllegalArgumentException("Размер зала: от 1 до 100 рядов и от 1 до 100 мест в ряду");
        }
        this.rows = rows;
        this.seatsPerRow = seatsPerRow;
        this.seats = new SeatStatus[rows][seatsPerRow];
        for (SeatStatus[] row : seats) {
            java.util.Arrays.fill(row, SeatStatus.FREE);
        }
    }

    public int getRows() {
        return rows;
    }

    public int getSeatsPerRow() {
        return seatsPerRow;
    }

    public int getCapacity() {
        return rows * seatsPerRow;
    }

    public boolean isInside(int row, int firstSeat, int count) {
        return row >= 1 && row <= rows && firstSeat >= 1 && count >= 1
                && firstSeat <= seatsPerRow && count <= seatsPerRow - firstSeat + 1;
    }

    public boolean isFree(int row, int firstSeat, int count) {
        for (int i = 0; i < count; i++) {
            if (seats[row - 1][firstSeat - 1 + i] != SeatStatus.FREE) {
                return false;
            }
        }
        return true;
    }

    public void set(int row, int firstSeat, int count, SeatStatus status) {
        for (int i = 0; i < count; i++) {
            seats[row - 1][firstSeat - 1 + i] = status;
        }
    }

    public SeatStatus get(int row, int seat) {
        return seats[row - 1][seat - 1];
    }

    public int[] findAdjacentFree(int count) {
        if (count < 1 || count > seatsPerRow) {
            return null;
        }
        for (int row = 1; row <= rows; row++) {
            int run = 0;
            for (int seat = 1; seat <= seatsPerRow; seat++) {
                run = seats[row - 1][seat - 1] == SeatStatus.FREE ? run + 1 : 0;
                if (run == count) {
                    return new int[]{row, seat - count + 1};
                }
            }
        }
        return null;
    }

    public int count(SeatStatus status) {
        int result = 0;
        for (SeatStatus[] row : seats) {
            for (SeatStatus seat : row) {
                if (seat == status) result++;
            }
        }
        return result;
    }

    public SeatStatus[][] copyOfSeats() {
        SeatStatus[][] copy = new SeatStatus[rows][];
        for (int i = 0; i < rows; i++) {
            copy[i] = seats[i].clone();
        }
        return copy;
    }
}
