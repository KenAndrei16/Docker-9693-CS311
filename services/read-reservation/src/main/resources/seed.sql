INSERT INTO reservations (id, guest_name, guest_email, room_type, room_number, check_in, check_out, num_guests, status, total_price) VALUES
 ('seed-001','Maria Santos','maria.santos@example.com','DOUBLE','204','2026-12-20','2026-12-23',2,'CONFIRMED',7500.00),
 ('seed-002','Juan Dela Cruz','juan.dc@example.com','SINGLE','101','2026-12-18','2026-12-19',1,'CHECKED_IN',2200.00),
 ('seed-003','Ana Reyes','ana.reyes@example.com','SUITE','501','2026-12-24','2026-12-28',3,'CONFIRMED',22000.00),
 ('seed-004','Carlo Mendoza','carlo.m@example.com','DOUBLE','210','2026-11-30','2026-12-02',2,'CHECKED_OUT',5000.00),
 ('seed-005','Liza Ramos','liza.ramos@example.com','SINGLE','105','2027-01-05','2027-01-07',1,'CANCELLED',4400.00)
ON CONFLICT (id) DO NOTHING;
