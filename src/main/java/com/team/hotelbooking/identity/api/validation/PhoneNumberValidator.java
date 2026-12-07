package com.team.hotelbooking.identity.api.validation;

import com.team.hotelbooking.identity.domain.exception.IdentityException;
import com.team.hotelbooking.identity.domain.service.PhoneNumberPolicy;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public final class PhoneNumberValidator implements ConstraintValidator<ValidPhoneNumber, String> {

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }
    try {
      PhoneNumberPolicy.normalize(value);
      return true;
    } catch (IdentityException error) {
      context.disableDefaultConstraintViolation();
      context.buildConstraintViolationWithTemplate(error.getMessage()).addConstraintViolation();
      return false;
    }
  }
}
