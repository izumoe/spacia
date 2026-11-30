package radio.spacia.transport;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Bounded, one-use capabilities issued by an authenticated Minecraft session. */
public final class CapabilityRegistry {
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Grant> pending = new HashMap<>();
    private final Map<String, Grant> claimed = new HashMap<>();
    private final int capacity;

    public CapabilityRegistry(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("Invalid capability capacity");
        this.capacity = capacity;
    }

    public synchronized byte[] issue(UUID session, Instant expires) {
        java.util.Objects.requireNonNull(session);
        java.util.Objects.requireNonNull(expires);
        Instant now = Instant.now();
        pending.values().removeIf(grant -> !grant.expires().isAfter(now));
        claimed.values().removeIf(grant -> !grant.expires().isAfter(now));
        if (!expires.isAfter(now) || expires.isAfter(now.plusSeconds(300))) {
            throw new IllegalArgumentException("Capability lifetime must be between zero and five minutes");
        }
        if (pending.size() + claimed.size() >= capacity) throw new IllegalStateException("Capability capacity reached");
        byte[] token = new byte[32];
        random.nextBytes(token);
        pending.put(hash(token), new Grant(session, expires, new java.util.concurrent.atomic.AtomicBoolean()));
        return token;
    }

    synchronized Optional<Grant> consumeGrant(byte[] token, Instant now) {
        if (token == null || token.length != 32) return Optional.empty();
        Grant grant = pending.remove(hash(token));
        if (grant == null || !grant.expires().isAfter(now)) return Optional.empty();
        claimed.put(hash(token), grant);
        return Optional.of(grant);
    }

    public synchronized void revoke(UUID session) {
        pending.values().removeIf(grant -> grant.session().equals(session));
        claimed.values().removeIf(grant -> {
            if (!grant.session().equals(session)) return false;
            grant.revoked().set(true);
            return true;
        });
    }

    synchronized void releaseGrant(Grant grant) {
        claimed.values().removeIf(value -> value == grant);
    }

    private static String hash(byte[] token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    record Grant(UUID session, Instant expires, java.util.concurrent.atomic.AtomicBoolean revoked) {
        boolean valid() { return !revoked.get(); }
    }
}
