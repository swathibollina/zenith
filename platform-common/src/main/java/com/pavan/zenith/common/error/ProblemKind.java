package com.pavan.zenith.common.error;

/**
 * The three ways a business rule can refuse a request, named in business language. The web layer
 * translates each kind to an HTTP status; the domain never mentions HTTP.
 *
 * <p>The written rule (Task 1.8, Step 2):
 *
 * <ul>
 *   <li>{@link #NOT_FOUND} - the thing the request points at does not exist. HTTP 404.
 *   <li>{@link #STATE_CONFLICT} - the request is fine, but the resource's current state forbids it.
 *       Change the state (or wait for it to change) and the same request could succeed. HTTP 409.
 *   <li>{@link #UNPROCESSABLE} - the request can never succeed no matter what state the resource is
 *       in. Retrying is pointless. HTTP 422. (No catalog rule needs this yet; the slot is reserved
 *       so the next service does not invent its own.)
 *   <li>{@link #PRECONDITION_FAILED} - the request said "apply this only if the resource is still
 *       at the version I read", and it no longer is. Read the fresh state and retry. HTTP 412 (Task
 *       1.9: optimistic concurrency via the If-Match header).
 * </ul>
 */
public enum ProblemKind {
  NOT_FOUND,
  STATE_CONFLICT,
  UNPROCESSABLE,
  PRECONDITION_FAILED
}
