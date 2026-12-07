package com.team.hotelbooking.identity.application.command;

public record LoginCommand(String email, String password, boolean rememberMe, String clientIp) {

  public LoginCommand(String email, String password) {
    this(email, password, false, null);
  }

  public LoginCommand(String email, String password, boolean rememberMe) {
    this(email, password, rememberMe, null);
  }

  @Override
  public String toString() {
    return "LoginCommand[credentials=REDACTED]";
  }
}
