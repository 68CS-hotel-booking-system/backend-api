-- Chỉ dùng cho DB local hotel_booking đã chạy migration hoa hồng với version cũ.
-- Sao lưu DB trước khi chạy. Không dùng flyway repair hoặc xóa lịch sử để chạy lại DDL.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '30s';
LOCK TABLE public.flyway_schema_history IN EXCLUSIVE MODE;

DO $repair$
DECLARE
    old_count INTEGER;
    new_count INTEGER;
    changed_count INTEGER;
BEGIN
    IF current_database() <> 'hotel_booking' THEN
        RAISE EXCEPTION 'Expected local database hotel_booking, got %', current_database();
    END IF;
    IF to_regclass('public.booking_commissions') IS NULL
       OR to_regclass('public.hotel_contract_renewals') IS NULL THEN
        RAISE EXCEPTION 'Commission tables are missing; this repair must not create or replay their DDL';
    END IF;

    SELECT count(*) INTO old_count FROM public.flyway_schema_history
        WHERE version = '20261122120000000';
    SELECT count(*) INTO new_count FROM public.flyway_schema_history
        WHERE version = '20261124110000000';

    IF old_count = 0 AND new_count = 1 AND EXISTS (
        SELECT 1 FROM public.flyway_schema_history
        WHERE version = '20261124110000000'
          AND script = 'V20261124110000000__booking_commission_snapshots.sql'
          AND checksum = -965477917 AND success AND type = 'SQL'
    ) THEN
        RAISE NOTICE 'Commission migration history is already aligned';
        RETURN;
    END IF;

    IF old_count <> 1 OR new_count <> 0 OR NOT EXISTS (
        SELECT 1 FROM public.flyway_schema_history
        WHERE version = '20261122120000000'
          AND script = 'V20261122120000000__booking_commission_snapshots.sql'
          AND checksum = -965477917 AND success AND type = 'SQL'
    ) THEN
        RAISE EXCEPTION 'Unexpected migration history/checksum; no alignment was made';
    END IF;

    -- Hai file có nội dung giống hệt; chỉ đổi định danh, giữ checksum và mốc thực thi.
    UPDATE public.flyway_schema_history
       SET version = '20261124110000000',
           script = 'V20261124110000000__booking_commission_snapshots.sql'
     WHERE version = '20261122120000000'
       AND script = 'V20261122120000000__booking_commission_snapshots.sql'
       AND checksum = -965477917 AND success AND type = 'SQL';
    GET DIAGNOSTICS changed_count = ROW_COUNT;
    IF changed_count <> 1 THEN
        RAISE EXCEPTION 'Expected to align exactly one row, got %', changed_count;
    END IF;
END;
$repair$;

COMMIT;
