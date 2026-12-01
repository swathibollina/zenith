package com.pavan.zenith.common.web.error;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

// The recipe Boot runs automatically in every service that has the
// platform-common jar on its classpath. No service imports anything, scans
// anything, or copies anything - the jar's presence is the whole mechanism.
@AutoConfiguration // marks this class as one of those auto-run recipes
public class ErrorContractAutoConfiguration {

  // @Bean = "Spring, call this method once and keep the object it returns."
  // That object is our net; once it exists as a bean, Spring's web layer
  // notices the @RestControllerAdvice on it and starts routing escaped
  // exceptions to it.
  @Bean
  GlobalErrorHandler globalErrorHandler() {
    return new GlobalErrorHandler();
  }

  @Bean // and the ticket-handing filter; Spring auto-places filters around requests
  TraceIdFilter traceIdFilter() {
    return new TraceIdFilter();
  }
}
