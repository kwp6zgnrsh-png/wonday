package com.wonday.wonbankapi.session;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.session.MapSession;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.data.redis.RedisSessionMapper;

/** Spring Session-compatible hashes; an invalidated session can never be recreated by a late save. */
public final class AtomicRedisSessionRepository implements SessionRepository<AtomicRedisSessionRepository.RedisSession> {
    private static final String CREATION = "creationTime";
    private static final String ACCESSED = "lastAccessedTime";
    private static final String INTERVAL = "maxInactiveInterval";
    private static final String ATTRIBUTE = "sessionAttr:";

    // Existence, metadata validation, ID rotation, delta and TTL are one Redis operation.
    private static final byte[] SAVE = bytes("""
        if ARGV[1] == '1' then
            if redis.call('EXISTS', KEYS[2]) == 1 then return -1 end
        else
            if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
            if redis.call('HEXISTS', KEYS[1], 'creationTime') == 0 or
               redis.call('HEXISTS', KEYS[1], 'lastAccessedTime') == 0 or
               redis.call('HEXISTS', KEYS[1], 'maxInactiveInterval') == 0 then
                redis.call('DEL', KEYS[1]); return 0
            end
            if KEYS[1] ~= KEYS[2] then
                if redis.call('EXISTS', KEYS[2]) == 1 then return -1 end
                redis.call('RENAME', KEYS[1], KEYS[2])
            end
        end
        for i = 3, #ARGV, 3 do
            if ARGV[i] == 'D' then redis.call('HDEL', KEYS[2], ARGV[i + 1])
            else redis.call('HSET', KEYS[2], ARGV[i + 1], ARGV[i + 2]) end
        end
        if ARGV[2] == '-1' then redis.call('PERSIST', KEYS[2])
        elseif ARGV[2] ~= '-2' then redis.call('PEXPIREAT', KEYS[2], ARGV[2]) end
        return 1
        """);

    // Do not delete a session another request has refreshed since this snapshot was read.
    private static final byte[] DELETE_UNCHANGED = bytes("""
        local fields = {'creationTime', 'lastAccessedTime', 'maxInactiveInterval'}
        for i = 1, 3 do
            local actual = redis.call('HGET', KEYS[1], fields[i])
            if ARGV[i * 2 - 1] == '0' then
                if actual then return 0 end
            elseif actual ~= ARGV[i * 2] then return 0 end
        end
        return redis.call('DEL', KEYS[1])
        """);

    private final RedisTemplate<String, Object> redis;
    private final RedisSerializer<Object> values;
    private final String prefix;
    private final Duration timeout;
    private final RedisSessionMapper mapper = new RedisSessionMapper();

    public AtomicRedisSessionRepository(RedisTemplate<String, Object> redis,
            RedisSerializer<Object> values, String namespace, Duration timeout) {
        this.redis = redis;
        this.values = values;
        this.prefix = namespace + ":sessions:";
        this.timeout = timeout;
    }

    @Override
    public RedisSession createSession() {
        MapSession cached = new MapSession();
        cached.setMaxInactiveInterval(this.timeout);
        return new RedisSession(cached, true);
    }

    @Override
    public @Nullable RedisSession findById(String id) {
        Map<String, Object> entries = this.redis.<String, Object>opsForHash().entries(key(id));
        if (entries.isEmpty()) return null;
        MapSession cached;
        try {
            cached = this.mapper.apply(id, entries);
        }
        catch (IllegalStateException | ClassCastException invalid) {
            deleteUnchanged(id, entries);
            return null;
        }
        if (cached.isExpired()) {
            deleteUnchanged(id, entries);
            return null;
        }
        return new RedisSession(cached, false);
    }

    @Override
    public void save(RedisSession session) {
        Map<String, Object> delta = new HashMap<>(session.delta);
        // Response commit and filter completion may save the same SSE session twice.
        // Validate an unchanged session, but preserve its existing data and TTL.
        boolean unchanged = !session.isNew && delta.isEmpty();
        if (session.isNew) {
            delta.put(CREATION, session.getCreationTime().toEpochMilli());
            delta.put(INTERVAL, (int) session.getMaxInactiveInterval().getSeconds());
            session.getAttributeNames().forEach(name -> delta.put(ATTRIBUTE + name, session.getAttribute(name)));
        }
        if (!unchanged) delta.put(ACCESSED, session.getLastAccessedTime().toEpochMilli());
        // -2 preserves TTL, including an externally shortened expiry or ID-only rotation.
        long expires = unchanged ? -2 : (session.getMaxInactiveInterval().isNegative() ? -1
            : session.getLastAccessedTime().plus(session.getMaxInactiveInterval()).toEpochMilli());
        List<byte[]> arguments = new ArrayList<>();
        arguments.add(bytes(key(session.originalId)));
        arguments.add(bytes(key(session.getId())));
        arguments.add(bytes(session.isNew ? "1" : "0"));
        arguments.add(bytes(Long.toString(expires)));
        delta.forEach((field, value) -> {
            arguments.add(bytes(value == null ? "D" : "W"));
            arguments.add(bytes(field));
            arguments.add(value == null ? new byte[0] : serialized(value));
        });
        Long result = execute(SAVE, 2, arguments);
        if (result == null || result < 0) throw new IllegalStateException("Session ID collision");
        // A zero result is an already logged-out/expired request: discard its late delta.
        session.isNew = false;
        session.originalId = session.getId();
        session.delta.clear();
    }

    @Override
    public void deleteById(String id) {
        this.redis.delete(key(id));
    }

    private void deleteUnchanged(String id, Map<String, Object> entries) {
        List<byte[]> arguments = new ArrayList<>();
        arguments.add(bytes(key(id)));
        for (String field : List.of(CREATION, ACCESSED, INTERVAL)) {
            Object value = entries.get(field);
            arguments.add(bytes(value == null ? "0" : "1"));
            arguments.add(value == null ? new byte[0] : serialized(value));
        }
        execute(DELETE_UNCHANGED, 1, arguments);
    }

    private Long execute(byte[] script, int keys, List<byte[]> arguments) {
        return this.redis.execute((RedisCallback<Long>) connection ->
            connection.scriptingCommands().eval(script, ReturnType.INTEGER, keys, arguments.toArray(byte[][]::new)));
    }

    private byte[] serialized(Object value) {
        byte[] result = this.values.serialize(value);
        if (result == null) throw new IllegalStateException("Session value could not be serialized");
        return result;
    }

    private String key(String id) { return this.prefix + id; }
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    public static final class RedisSession implements Session {
        private final MapSession cached;
        private final Map<String, Object> delta = new HashMap<>();
        private String originalId;
        private boolean isNew;

        private RedisSession(MapSession cached, boolean isNew) {
            this.cached = cached;
            this.originalId = cached.getId();
            this.isNew = isNew;
        }

        @Override public String getId() { return this.cached.getId(); }
        @Override public String changeSessionId() { return this.cached.changeSessionId(); }
        @Override public <T> @Nullable T getAttribute(String name) { return this.cached.getAttribute(name); }
        @Override public Set<String> getAttributeNames() { return this.cached.getAttributeNames(); }
        @Override public void setAttribute(String name, @Nullable Object value) {
            this.cached.setAttribute(name, value);
            this.delta.put(ATTRIBUTE + name, value);
        }
        @Override public void removeAttribute(String name) { setAttribute(name, null); }
        @Override public Instant getCreationTime() { return this.cached.getCreationTime(); }
        @Override public void setLastAccessedTime(Instant value) {
            this.cached.setLastAccessedTime(value);
            this.delta.put(ACCESSED, value.toEpochMilli());
        }
        @Override public Instant getLastAccessedTime() { return this.cached.getLastAccessedTime(); }
        @Override public void setMaxInactiveInterval(Duration value) {
            this.cached.setMaxInactiveInterval(value);
            this.delta.put(INTERVAL, (int) value.getSeconds());
        }
        @Override public Duration getMaxInactiveInterval() { return this.cached.getMaxInactiveInterval(); }
        @Override public boolean isExpired() { return this.cached.isExpired(); }
    }
}
