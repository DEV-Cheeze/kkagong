package kkagong.be.global.room;

import java.time.Duration;
import java.time.Instant;

public record RoomCoffee(long remainingMs, Instant sampledAt, Instant drainsUntil) {

  public static final long FULL_CUP_MS = 25 * 60_000L;

  public Snapshot snapshot(Instant now) {
    Instant at = now.isBefore(sampledAt) ? sampledAt : now;
    Instant countedUntil = at.isBefore(drainsUntil) ? at : drainsUntil;
    long remaining = Math.max(0, remainingMs - Duration.between(sampledAt, countedUntil).toMillis());
    long draining = Math.max(0, Duration.between(at, drainsUntil).toMillis());
    return new Snapshot(remaining, Math.min(remaining, draining));
  }

  public record Snapshot(long remainingMs, long drainingMs) {
  }
}
