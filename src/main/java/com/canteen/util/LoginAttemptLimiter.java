package com.canteen.util;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts failed logins for one email address and blocks more tries for a short time.
 * Counters live in memory, so a restart clears them. The map holds at most a
 * few thousand short keys, because each key is cut to the longest email length.
 */
@Component
public class LoginAttemptLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);
    private static final int MAX_TRACKED_EMAILS = 10_000;
    private static final int MAX_KEY_LENGTH = 254;

    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Refuses the try while the email address is locked.
     */
    public void checkAllowed(String email) {
        String key = keyOf(email);
        Attempt attempt = attempts.get(key);
        if (attempt == null || attempt.lockedUntil() == null) {
            return;
        }
        Instant now = Instant.now(clock);
        if (now.isBefore(attempt.lockedUntil())) {
            long minutes = Math.max(1, (Duration.between(now, attempt.lockedUntil()).toSeconds() + 59) / 60);
            throw ApiException.tooManyRequests(
                    "Too many failed login attempts. Try again in " + minutes
                            + (minutes == 1 ? " minute." : " minutes."));
        }
        attempts.remove(key, attempt);
    }

    /**
     * Counts one failed try. The fifth failure in a row locks the address.
     */
    public void recordFailure(String email) {
        String key = keyOf(email);
        Instant now = Instant.now(clock);
        if (attempts.size() >= MAX_TRACKED_EMAILS) {
            purge(now);
        }
        attempts.compute(key, (ignored, old) -> {
            if (old == null || old.lockedUntil() != null
                    || Duration.between(old.lastFailure(), now).compareTo(LOCK_DURATION) > 0) {
                return new Attempt(1, now, null);
            }
            int failures = old.failures() + 1;
            Instant lockedUntil = failures >= MAX_FAILURES ? now.plus(LOCK_DURATION) : null;
            return new Attempt(failures, now, lockedUntil);
        });
    }

    /**
     * Clears the counter after a good login.
     */
    public void recordSuccess(String email) {
        attempts.remove(keyOf(email));
    }

    /**
     * Keeps every key short, so a very long email in the body cannot grow the map.
     * No real email address is longer than 254 characters.
     */
    private String keyOf(String email) {
        return email.length() > MAX_KEY_LENGTH ? email.substring(0, MAX_KEY_LENGTH) : email;
    }

    private void purge(Instant now) {
        attempts.entrySet().removeIf(entry -> {
            Attempt attempt = entry.getValue();
            if (attempt.lockedUntil() != null) {
                return !now.isBefore(attempt.lockedUntil());
            }
            return Duration.between(attempt.lastFailure(), now).compareTo(LOCK_DURATION) > 0;
        });
    }

    record Attempt(int failures, Instant lastFailure, Instant lockedUntil) {
    }
}
