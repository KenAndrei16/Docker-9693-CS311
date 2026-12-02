package reservation;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.Status;
import io.grpc.protobuf.services.ProtoReflectionService;
import io.grpc.stub.StreamObserver;
import reservation.grpc.*;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class ReadReservationService {

    private static final String COLS =
        "id, guest_name, guest_email, room_type, room_number, check_in, check_out, "
      + "num_guests, status, total_price, created_at";

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(env("GRPC_PORT", "50051"));
        String dbUrl = env("DATABASE_URL",
            "postgres://read_user:read_dev_password@localhost:5432/read_reservations");

        Db db = new Db(dbUrl);
        db.waitUntilReady(30);
        db.runScript("/schema.sql");
        if (!"false".equalsIgnoreCase(env("SEED_DATA", "true"))) {
            db.runScript("/seed.sql");
        }

        Server server = ServerBuilder.forPort(port)
            .addService(new ReadImpl(db))
            .addService(ProtoReflectionService.newInstance())
            .build()
            .start();
        System.out.println("read-reservation gRPC server listening on :" + port);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.shutdown();
            try { server.awaitTermination(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        }));
        server.awaitTermination();
    }

    private static String env(String k, String def) {
        String v = System.getenv(k);
        return (v == null || v.isBlank()) ? def : v;
    }

    static class Db {
        private final String jdbcUrl, user, pass;

        Db(String databaseUrl) {
            URI u = URI.create(databaseUrl);
            String[] ui = u.getUserInfo() == null ? new String[]{"", ""} : u.getUserInfo().split(":", 2);
            this.user = ui[0];
            this.pass = ui.length > 1 ? ui[1] : "";
            int p = u.getPort() == -1 ? 5432 : u.getPort();
            this.jdbcUrl = "jdbc:postgresql://" + u.getHost() + ":" + p + u.getPath();
        }

        Connection conn() throws SQLException {
            return DriverManager.getConnection(jdbcUrl, user, pass);
        }

        void waitUntilReady(int attempts) throws InterruptedException {
            for (int i = 1; i <= attempts; i++) {
                try (Connection c = conn()) { return; }
                catch (SQLException e) {
                    System.out.println("Waiting for database (" + i + "/" + attempts + "): " + e.getMessage());
                    Thread.sleep(2000);
                }
            }
            throw new IllegalStateException("Database not reachable");
        }

        void runScript(String resource) throws IOException, SQLException {
            String sql;
            try (InputStream in = ReadReservationService.class.getResourceAsStream(resource)) {
                if (in == null) throw new IOException("Missing resource " + resource);
                sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            try (Connection c = conn(); Statement st = c.createStatement()) {
                for (String stmt : sql.split(";\\s*\\n")) {
                    if (!stmt.isBlank()) st.execute(stmt);
                }
            }
        }
    }

    static class ReadImpl extends ReservationReadServiceGrpc.ReservationReadServiceImplBase {
        private final Db db;
        ReadImpl(Db db) { this.db = db; }

        @Override
        public void getReservation(GetReservationRequest req, StreamObserver<GetReservationResponse> out) {
            if (req.getId().isBlank()) {
                out.onError(Status.INVALID_ARGUMENT.withDescription("id is required").asRuntimeException());
                return;
            }
            try (Connection c = db.conn();
                 PreparedStatement ps = c.prepareStatement("SELECT " + COLS + " FROM reservations WHERE id = ?")) {
                ps.setString(1, req.getId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        out.onError(Status.NOT_FOUND
                            .withDescription("Reservation " + req.getId() + " not found").asRuntimeException());
                        return;
                    }
                    out.onNext(GetReservationResponse.newBuilder().setReservation(map(rs)).build());
                    out.onCompleted();
                }
            } catch (SQLException e) { fail(out, e); }
        }

        @Override
        public void listReservations(ListReservationsRequest req, StreamObserver<ListReservationsResponse> out) {
            query(new Filter(null, null, null, null, null, req.getPage(), req.getPageSize()), out);
        }

        @Override
        public void searchReservations(SearchReservationsRequest req, StreamObserver<ListReservationsResponse> out) {
            query(new Filter(req.getQuery(), req.getStatus(), req.getRoomType(),
                             req.getCheckInFrom(), req.getCheckInTo(), req.getPage(), req.getPageSize()), out);
        }

        @Override
        public void applyChange(ApplyChangeRequest req, StreamObserver<ApplyChangeResponse> out) {
            Reservation r = req.getReservation();
            if (r.getId().isBlank()) {
                out.onError(Status.INVALID_ARGUMENT.withDescription("reservation.id is required").asRuntimeException());
                return;
            }
            try (Connection c = db.conn()) {
                switch (req.getType()) {
                    case UPSERT -> {
                        String sql = "INSERT INTO reservations (" + COLS + ") VALUES "
                            + "(?,?,?,?,?,?::date,?::date,?,?,?, COALESCE(NULLIF(?, '')::timestamptz, now())) "
                            + "ON CONFLICT (id) DO UPDATE SET guest_name=EXCLUDED.guest_name, "
                            + "guest_email=EXCLUDED.guest_email, room_type=EXCLUDED.room_type, "
                            + "room_number=EXCLUDED.room_number, check_in=EXCLUDED.check_in, "
                            + "check_out=EXCLUDED.check_out, num_guests=EXCLUDED.num_guests, "
                            + "status=EXCLUDED.status, total_price=EXCLUDED.total_price";
                        try (PreparedStatement ps = c.prepareStatement(sql)) {
                            ps.setString(1, r.getId());
                            ps.setString(2, r.getGuestName());
                            ps.setString(3, r.getGuestEmail());
                            ps.setString(4, r.getRoomType());
                            ps.setString(5, r.getRoomNumber());
                            ps.setString(6, r.getCheckIn());
                            ps.setString(7, r.getCheckOut());
                            ps.setInt(8, r.getNumGuests() == 0 ? 1 : r.getNumGuests());
                            ps.setString(9, r.getStatus().isBlank() ? "CONFIRMED" : r.getStatus());
                            ps.setBigDecimal(10, java.math.BigDecimal.valueOf(r.getTotalPrice()));
                            ps.setString(11, r.getCreatedAt());
                            ps.executeUpdate();
                        }
                    }
                    case DELETE -> {
                        try (PreparedStatement ps = c.prepareStatement("DELETE FROM reservations WHERE id = ?")) {
                            ps.setString(1, r.getId());
                            ps.executeUpdate();
                        }
                    }
                    default -> {
                        out.onError(Status.INVALID_ARGUMENT.withDescription("unknown change type").asRuntimeException());
                        return;
                    }
                }
                out.onNext(ApplyChangeResponse.newBuilder().setSuccess(true).setMessage("ok").build());
                out.onCompleted();
            } catch (SQLException e) {
                if ("22007".equals(e.getSQLState()) || "22008".equals(e.getSQLState())) {
                    out.onError(Status.INVALID_ARGUMENT.withDescription("invalid date value").asRuntimeException());
                } else fail(out, e);
            }
        }

        record Filter(String q, String status, String roomType, String from, String to, int page, int size) { }

        private void query(Filter f, StreamObserver<ListReservationsResponse> out) {
            int page = Math.max(1, f.page());
            int size = f.size() <= 0 ? 20 : Math.min(f.size(), 100);

            StringBuilder where = new StringBuilder(" WHERE 1=1");
            List<Object> params = new ArrayList<>();
            if (notBlank(f.q())) {
                where.append(" AND (guest_name ILIKE ? OR guest_email ILIKE ? OR room_number ILIKE ? OR id ILIKE ?)");
                String like = "%" + f.q().trim() + "%";
                for (int i = 0; i < 4; i++) params.add(like);
            }
            if (notBlank(f.status()))   { where.append(" AND status = ?");     params.add(f.status().trim().toUpperCase()); }
            if (notBlank(f.roomType())) { where.append(" AND room_type = ?");  params.add(f.roomType().trim().toUpperCase()); }
            if (notBlank(f.from()))     { where.append(" AND check_in >= ?::date"); params.add(f.from().trim()); }
            if (notBlank(f.to()))       { where.append(" AND check_in <= ?::date"); params.add(f.to().trim()); }

            try (Connection c = db.conn()) {
                int total;
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM reservations" + where)) {
                    bind(ps, params);
                    try (ResultSet rs = ps.executeQuery()) { rs.next(); total = rs.getInt(1); }
                }
                ListReservationsResponse.Builder resp = ListReservationsResponse.newBuilder()
                    .setTotal(total).setPage(page).setPageSize(size);

                String sql = "SELECT " + COLS + " FROM reservations" + where
                           + " ORDER BY check_in DESC, id LIMIT ? OFFSET ?";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    int i = bind(ps, params);
                    ps.setInt(i++, size);
                    ps.setInt(i, (page - 1) * size);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) resp.addReservations(map(rs));
                    }
                }
                out.onNext(resp.build());
                out.onCompleted();
            } catch (SQLException e) {
                if ("22007".equals(e.getSQLState()) || "22008".equals(e.getSQLState())) {
                    out.onError(Status.INVALID_ARGUMENT
                        .withDescription("dates must be YYYY-MM-DD").asRuntimeException());
                } else fail(out, e);
            }
        }

        private static int bind(PreparedStatement ps, List<Object> params) throws SQLException {
            int i = 1;
            for (Object p : params) ps.setObject(i++, p);
            return i;
        }

        private static boolean notBlank(String s) { return s != null && !s.isBlank(); }

        private static Reservation map(ResultSet rs) throws SQLException {
            return Reservation.newBuilder()
                .setId(rs.getString("id"))
                .setGuestName(rs.getString("guest_name"))
                .setGuestEmail(rs.getString("guest_email"))
                .setRoomType(rs.getString("room_type"))
                .setRoomNumber(rs.getString("room_number"))
                .setCheckIn(rs.getString("check_in"))
                .setCheckOut(rs.getString("check_out"))
                .setNumGuests(rs.getInt("num_guests"))
                .setStatus(rs.getString("status"))
                .setTotalPrice(rs.getBigDecimal("total_price").doubleValue())
                .setCreatedAt(rs.getTimestamp("created_at").toInstant().toString())
                .build();
        }

        private static void fail(StreamObserver<?> out, SQLException e) {
            e.printStackTrace();
            out.onError(Status.INTERNAL.withDescription("database error").asRuntimeException());
        }
    }
}
