package com.team.hotelbooking.database.migration;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

class LegacyCommissionMigrationUpgradeTests {
  @TempDir Path legacy;

  @Test
  @DisplayName(
      "Căn chỉnh version hoa hồng cũ, chặn checksum sai và giữ nguyên dữ liệu khi nâng cấp")
  void shouldAlignLegacyHistoryAndApplyMissingMigrationsWithoutChangingExistingData()
      throws Exception {
    // Mô phỏng code cũ: hoa hồng ở version 22/11 và chưa có migration idempotency 23/11.
    try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
      for (Path path : files.toList()) {
        String name = path.getFileName().toString();
        if (!name.startsWith("V")
            || name.compareTo("V20261124180000000__z.sql") > 0
            || name.startsWith("V20261123100000000__")) continue;
        String oldName = name.replace("V20261124110000000__", "V20261122120000000__");
        Files.copy(path, legacy.resolve(oldName));
      }
    }
    try (var postgres =
        new PostgreSQLContainer(DockerImageName.parse("postgres:17"))
            .withDatabaseName("hotel_booking")) {
      postgres.start();
      var ds =
          new DriverManagerDataSource(
              postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
      Flyway.configure()
          .dataSource(ds)
          .locations("filesystem:" + legacy.toAbsolutePath())
          .load()
          .migrate();
      var jdbc = new JdbcTemplate(ds);
      UUID user = UUID.randomUUID(),
          hotel = UUID.randomUUID(),
          booking = UUID.randomUUID(),
          contract = UUID.randomUUID();
      jdbc.update(
          "INSERT INTO users(id,email,password_hash,full_name,phone,status,email_verified_at) VALUES (?,'legacy@example.test','unused','Khách cũ','+84912349999','active',now())",
          user);
      jdbc.update(
          "INSERT INTO hotels(id,owner_user_id,city_id,name,slug,address,status) VALUES (?,?,'822cafba-73f6-4ec0-bae7-71804535cae3','Legacy','legacy-commission','Đà Nẵng','ACTIVE')",
          hotel,
          user);
      jdbc.update(
          "INSERT INTO hotel_contracts(id,contract_code,hotel_id,owner_user_id,commission_rate,commission_basis,starts_at,ends_at,status,created_by_user_id) VALUES (?,'LEGACY',?,?,10,'AFTER_DISCOUNT','2027-01-01Z','2028-01-01Z','ACTIVE',?)",
          contract,
          hotel,
          user,
          user);
      jdbc.update(
          "INSERT INTO bookings(id,booking_code,customer_id,hotel_id,booker_name_snapshot,booker_email_snapshot,booker_phone_snapshot,guest_name_snapshot,guest_email_snapshot,guest_phone_snapshot,check_in,check_out,days,nights,status,room_subtotal_amount,subtotal_amount,total_amount) VALUES (?,'LEGACY',?,?,'Khách','legacy@example.test','0900000000','Khách','legacy@example.test','0900000000','2027-06-01','2027-06-03',3,2,'CONFIRMED',1000000,1000000,1000000)",
          booking,
          user,
          hotel);
      jdbc.update(
          "INSERT INTO booking_commissions(booking_id,contract_id,owner_user_id,commission_rate,basis_amount,platform_amount,owner_amount,captured_at) VALUES (?,?,?,10,1000000,100000,900000,now())",
          booking,
          contract,
          user);
      var usersBefore = jdbc.queryForList("SELECT * FROM users ORDER BY id");
      var bookingsBefore =
          jdbc.queryForList(
              "SELECT id,booking_code,customer_id,total_amount,status::text FROM bookings ORDER BY id");
      var commissionsBefore =
          jdbc.queryForList("SELECT * FROM booking_commissions ORDER BY booking_id");
      // Kịch bản khôi phục kết thúc ở migration voucher; migration mới hơn có test riêng.
      var current =
          Flyway.configure()
              .dataSource(ds)
              .locations("classpath:db/migration")
              .target("20261127160000000")
              .load();
      var invalid = current.validateWithResult();
      assertThat(invalid.validationSuccessful).isFalse();
      assertThat(invalid.invalidMigrations)
          .extracting(i -> i.version)
          .contains("20261122120000000", "20261123100000000", "20261124110000000");

      String sql = Files.readString(Path.of("ops/local/align-commission-migration.sql"));
      // Sai checksum phải dừng, không tự hợp thức hóa một migration khác nội dung.
      jdbc.update("UPDATE flyway_schema_history SET checksum=0 WHERE version='20261122120000000'");
      assertThatThrownBy(() -> jdbc.execute(sql))
          .isInstanceOf(org.springframework.dao.DataAccessException.class);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM flyway_schema_history WHERE version='20261122120000000'",
                  Long.class))
          .isEqualTo(1);
      jdbc.update(
          "UPDATE flyway_schema_history SET checksum=-965477917 WHERE version='20261122120000000'");
      jdbc.execute(sql);
      jdbc.execute(sql); // Chạy lại bản sửa không đổi thêm lịch sử.
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM flyway_schema_history WHERE version='20261122120000000'",
                  Long.class))
          .isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT checksum FROM flyway_schema_history WHERE version='20261124110000000'",
                  Integer.class))
          .isEqualTo(-965477917);
      assertThat(current.validateWithResult().validationSuccessful)
          .isFalse(); // Vẫn còn 23/11 chưa chạy.
      var upgrade =
          Flyway.configure()
              .dataSource(ds)
              .locations("classpath:db/migration")
              .target("20261127160000000")
              .outOfOrder(true)
              .load();
      assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(4);
      assertThat(current.validateWithResult().validationSuccessful).isTrue();
      assertThat(upgrade.migrate().migrationsExecuted).isZero();
      assertThat(jdbc.queryForList("SELECT * FROM users ORDER BY id")).isEqualTo(usersBefore);
      assertThat(
              jdbc.queryForList(
                  "SELECT id,booking_code,customer_id,total_amount,status::text FROM bookings ORDER BY id"))
          .isEqualTo(bookingsBefore);
      assertThat(jdbc.queryForList("SELECT * FROM booking_commissions ORDER BY booking_id"))
          .isEqualTo(commissionsBefore);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='bookings' AND column_name='idempotency_key'",
                  Long.class))
          .isEqualTo(1);
    }
  }
}
