package com.pavan.zenith.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// ============================================================================
// THE FRONT DOOR'S MAIN CLASS - AND THAT IS ALMOST ALL OF IT.
//
// Every outside request will pass through this application first. It applies
// the rules that are the same for every service (request ids, rate limits,
// size caps, browser rules, a first token check) and forwards the request to
// whichever service the path belongs to. It holds NO business logic and NO
// data of its own - which is exactly why it can restart or scale freely.
//
// Unlike every other zenith application, this one runs on Netty (an engine
// with a small crew of threads that never wait) instead of Tomcat (one
// thread per request). The startup log proves it: look for "Netty started".
// The price of that engine is one iron rule for all code in this module:
// NOTHING MAY BLOCK - no database calls, no Thread.sleep, no ordinary
// waiting HTTP calls. A blocked event-loop thread freezes every request
// parked on it, not just its own.
// ============================================================================
@SpringBootApplication
public class EdgeGatewayApplication {

  public static void main(final String[] args) {
    SpringApplication.run(EdgeGatewayApplication.class, args);
  }
}
