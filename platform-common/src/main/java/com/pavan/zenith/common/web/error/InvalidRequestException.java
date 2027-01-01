package com.pavan.zenith.common.web.error;

/**
 * A request that could not be translated into something the application understands: an unknown
 * enum value, a timezone that does not exist, two fields that must travel together arriving alone.
 *
 * <p>Adapters throw this deliberately instead of letting raw conversion exceptions escape. The
 * message is written for the caller's eyes, so the shared handler may safely quote it in the 400
 * response body. Raw exceptions get no such trust: anything unnamed falls through to the 500
 * handler, which says nothing.
 */
public class InvalidRequestException extends RuntimeException {

  public InvalidRequestException(final String message) {
    super(message);
  }
}
