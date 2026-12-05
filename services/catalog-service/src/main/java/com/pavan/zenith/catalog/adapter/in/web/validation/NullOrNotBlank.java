package com.pavan.zenith.catalog.adapter.in.web.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// For PATCH fields: absent (null) is fine - it means "leave unchanged" -
// but if a value IS sent, it must not be blank. @NotBlank cannot say this,
// because @NotBlank also rejects null.
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = NullOrNotBlankValidator.class)
@Documented
public @interface NullOrNotBlank {

  String message() default "must not be blank when present";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
