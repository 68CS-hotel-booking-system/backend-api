package com.team.hotelbooking.payment.application.command;

import java.util.UUID;

public record ProcessVnpayRefundCommand(
    UUID actorId, UUID refundId, String note, Long expectedVersion, String ipAddress) {}
