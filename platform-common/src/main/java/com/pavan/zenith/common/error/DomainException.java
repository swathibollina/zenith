package com.pavan.zenith.common.error;

/**
 * Shared parent of every broken-business-rule exception on the platform. Each service's domain
 * declares its own exceptions extending this class, and the one shared web handler maps them all to
 * HTTP without knowing any service's rules by name.
 *
 * <p>Subclasses state two facts about themselves, in business language only:
 *
 * <ul>
 *   <li>{@link #code()} - a stable machine-readable identifier such as {@code
 *       EVENT_ALREADY_CANCELLED}. Clients branch on it, so it must never change once published.
 *   <li>{@link #kind()} - which of the three refusal categories this rule belongs to, which is all
 *       the web layer needs to pick a status code.
 * </ul>
 *
 * <p>This class is deliberately framework-free: no Spring, no HTTP, no annotations. The domain may
 * depend on it precisely because it promises nothing about delivery.
 */
public abstract class DomainException extends RuntimeException {

  protected DomainException(final String message) {
    super(message);
  }

  /** Stable machine-readable identifier for this failure. Never change it once published. */
  public abstract String code();

  /** Which refusal category this rule belongs to. */
  public abstract ProblemKind kind();
}
