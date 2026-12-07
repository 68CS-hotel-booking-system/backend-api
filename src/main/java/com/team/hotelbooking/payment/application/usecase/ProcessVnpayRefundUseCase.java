package com.team.hotelbooking.payment.application.usecase;

import com.team.hotelbooking.payment.application.command.ProcessVnpayRefundCommand;
import com.team.hotelbooking.payment.application.result.RefundResult;

public interface ProcessVnpayRefundUseCase {
  RefundResult execute(ProcessVnpayRefundCommand command);
}
