ALTER TABLE hotels
    ADD COLUMN cancellation_policy VARCHAR(20) NOT NULL DEFAULT 'FLEXIBLE',
    ADD COLUMN free_cancellation_hours INTEGER NOT NULL DEFAULT 24,
    ADD COLUMN partial_refund_hours INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN partial_refund_percent SMALLINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_hotels_cancellation_policy CHECK (
        (cancellation_policy = 'FLEXIBLE'
            AND free_cancellation_hours BETWEEN 1 AND 720
            AND partial_refund_hours = 0
            AND partial_refund_percent = 0)
        OR (cancellation_policy = 'MODERATE'
            AND free_cancellation_hours BETWEEN 2 AND 720
            AND partial_refund_hours BETWEEN 1 AND 719
            AND free_cancellation_hours > partial_refund_hours
            AND partial_refund_percent BETWEEN 1 AND 99)
        OR (cancellation_policy = 'NON_REFUNDABLE'
            AND free_cancellation_hours = 0
            AND partial_refund_hours = 0
            AND partial_refund_percent = 0)
    );

ALTER TABLE bookings
    ADD COLUMN cancellation_policy_snapshot VARCHAR(20) NOT NULL DEFAULT 'FLEXIBLE',
    ADD COLUMN free_cancellation_until TIMESTAMPTZ,
    ADD COLUMN partial_refund_until TIMESTAMPTZ,
    ADD COLUMN partial_refund_percent SMALLINT NOT NULL DEFAULT 0
        CHECK (partial_refund_percent BETWEEN 0 AND 100),
    ADD COLUMN cancellation_fee_amount BIGINT NOT NULL DEFAULT 0
        CHECK (cancellation_fee_amount >= 0),
    ADD COLUMN refund_amount_snapshot BIGINT NOT NULL DEFAULT 0
        CHECK (refund_amount_snapshot >= 0);

UPDATE bookings
SET free_cancellation_until = ((check_in + check_in_time_snapshot) AT TIME ZONE 'Asia/Ho_Chi_Minh') - interval '24 hours'
WHERE free_cancellation_until IS NULL
  AND cancellation_policy_snapshot = 'FLEXIBLE';

ALTER TABLE payment_refunds
    ADD COLUMN refund_channel VARCHAR(20) NOT NULL DEFAULT 'VNPAY_ORIGINAL'
        CHECK (refund_channel IN ('VNPAY_ORIGINAL')),
    ADD COLUMN original_transaction_no VARCHAR(64),
    ADD COLUMN original_paid_at TIMESTAMPTZ;

UPDATE payment_refunds r
SET original_transaction_no = p.provider_transaction_no,
    original_paid_at = p.paid_at
FROM payment_transactions p
WHERE r.payment_id = p.id
  AND (r.original_transaction_no IS NULL OR r.original_paid_at IS NULL);

ALTER TABLE payment_refund_actions
    DROP CONSTRAINT IF EXISTS ck_refund_action_transition,
    ADD CONSTRAINT ck_refund_action_transition CHECK (
        (from_status = 'PENDING' AND to_status = 'PROCESSING')
        OR (from_status = 'PROCESSING' AND to_status = 'COMPLETED')
        OR (from_status = 'PENDING' AND to_status = 'COMPLETED')
    );
