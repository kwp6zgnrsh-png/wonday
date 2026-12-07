package com.wonday.wonbankapi.session;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.session.web.http.CookieHttpSessionIdResolver;
import org.springframework.session.web.http.DefaultCookieSerializer;
import java.util.function.Consumer;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.session.SessionRepository;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Tag("integration")
@Testcontainers
class AtomicRedisSessionRepositoryIntegrationTest {
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
        .withExposedPorts(6379);

    record Pair(AtomicRedisSessionRepository a, AtomicRedisSessionRepository b,
            StringRedisTemplate strings, RedisTemplate<String,Object> encoded, String prefix) {}

    private void repositories(Consumer<Pair> assertions) {
        String namespace = "test:atomic:" + UUID.randomUUID();
        var runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AtomicRedisSessionAutoConfiguration.class))
            .withBean(RedisConnectionFactory.class, () -> new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379)))
            .withPropertyValues("spring.session.data.redis.namespace=" + namespace, "server.servlet.session.timeout=2m");
        runner.run(first -> runner.run(second -> {
            assertThat(first).hasSingleBean(SessionRepository.class);
            assertThat(first).hasSingleBean(SessionRepositoryFilter.class);
            assertThat(second).hasSingleBean(SessionRepository.class);
            RedisConnectionFactory factory = first.getBean(RedisConnectionFactory.class);
            RedisTemplate<String,Object> encoded = new RedisTemplate<>();
            encoded.setConnectionFactory(factory);
            encoded.setKeySerializer(StringRedisSerializer.UTF_8);
            encoded.setHashKeySerializer(StringRedisSerializer.UTF_8);
            encoded.setHashValueSerializer(new JdkSerializationRedisSerializer());
            encoded.afterPropertiesSet();
            assertions.accept(new Pair(first.getBean(AtomicRedisSessionRepository.class),
                second.getBean(AtomicRedisSessionRepository.class), new StringRedisTemplate(factory), encoded,
                namespace + ":sessions:"));
        }));
    }

    @Test
    void sharesMetadataAttributesAndTtlAcrossInstancesWithoutLosingConcurrentDeltas() {
        repositories(p -> {
            var session = p.a.createSession();
            assertThat(session.getMaxInactiveInterval()).isEqualTo(Duration.ofMinutes(2));
            session.setAttribute("identity", "worker");
            p.a.save(session);
            String key = p.prefix + session.getId();
            assertThat(p.strings.opsForHash().keys(key)).contains("creationTime", "lastAccessedTime", "maxInactiveInterval");
            assertThat(p.strings.getExpire(key)).isBetween(1L, 120L);
            var first = p.a.findById(session.getId());
            var second = p.b.findById(session.getId());
            assertThat(first).isNotNull();
            assertThat(second).isNotNull();
            assertThat((String) second.getAttribute("identity")).isEqualTo("worker");
            assertThat(second.getCreationTime().toEpochMilli()).isEqualTo(session.getCreationTime().toEpochMilli());
            first.setAttribute("first", "one");
            second.setAttribute("second", "two");
            p.a.save(first);
            p.b.save(second);
            var combined = p.a.findById(session.getId());
            assertThat(combined.getAttributeNames()).contains("first", "second", "identity");
            combined.removeAttribute("identity");
            combined.setLastAccessedTime(Instant.now());
            combined.setMaxInactiveInterval(Duration.ofSeconds(30));
            p.a.save(combined);
            var changed = p.b.findById(session.getId());
            assertThat((Object) changed.getAttribute("identity")).isNull();
            assertThat(changed.getMaxInactiveInterval()).isEqualTo(Duration.ofSeconds(30));
            assertThat(changed.isExpired()).isFalse();
            assertThat(p.strings.opsForHash().hasKey(key, "sessionAttr:identity")).isFalse();
        });
    }

    @Test
    void lateSaveCannotRestoreDeletedOrExpiredSession() {
        repositories(p -> {
            for (boolean expire : List.of(false, true)) {
                var session = p.a.createSession();
                session.setAttribute("identity", "worker");
                p.a.save(session);
                var inFlight = p.a.findById(session.getId());
                String key = p.prefix + session.getId();
                if (expire) {
                    p.strings.expire(key, Duration.ofMillis(20));
                    await().atMost(Duration.ofSeconds(3)).until(() -> !p.strings.hasKey(key));
                }
                else p.b.deleteById(session.getId());
                inFlight.setAttribute("late", "discarded");
                p.a.save(inFlight);
                assertThat(p.strings.hasKey(key)).isFalse();
                assertThat(p.b.findById(session.getId())).isNull();
            }
        });
    }

    @Test
    void deletesIncompleteOrMalformedHashesInsteadOfFailingReadsAndLateSaves() {
        repositories(p -> {
            for (String missing : List.of("creationTime", "lastAccessedTime", "maxInactiveInterval")) {
                var session = p.a.createSession();
                p.a.save(session);
                String key = p.prefix + session.getId();
                p.strings.opsForHash().delete(key, missing);
                assertThat(p.a.findById(session.getId())).isNull();
                assertThat(p.strings.hasKey(key)).isFalse();
            }
            var session = p.a.createSession();
            p.a.save(session);
            var inFlight = p.a.findById(session.getId());
            String key = p.prefix + session.getId();
            p.strings.opsForHash().delete(key, "creationTime");
            p.b.save(inFlight);
            assertThat(p.strings.hasKey(key)).isFalse();
            var malformed = p.a.createSession();
            p.a.save(malformed);
            p.encoded.opsForHash().put(p.prefix + malformed.getId(), "creationTime", "not-a-number");
            assertThat(p.b.findById(malformed.getId())).isNull();
            assertThat(p.strings.hasKey(p.prefix + malformed.getId())).isFalse();
        });
    }

    @Test
    void rotatesIdAtomicallyAndRejectsLateRequestsUsingTheOldId() {
        repositories(p -> {
            var session = p.a.createSession();
            session.setAttribute("identity", "worker");
            p.a.save(session);
            String oldId = session.getId();
            var inFlight = p.b.findById(oldId);
            session.changeSessionId();
            p.a.save(session);
            assertThat(session.getId()).isNotEqualTo(oldId);
            assertThat(p.b.findById(oldId)).isNull();
            assertThat((String) p.b.findById(session.getId()).getAttribute("identity")).isEqualTo("worker");
            p.b.save(inFlight);
            assertThat(p.strings.hasKey(p.prefix + oldId)).isFalse();
        });
    }

    @Test
    void filterCompletionAfterSseReadyMustNotResetShortenedRedisExpiry() {
        repositories(p -> {
            var session = p.a.createSession();
            session.setAttribute("identity", "worker");
            p.a.save(session);
            String key = p.prefix + session.getId();
            var filter = new SessionRepositoryFilter<>(p.a);
            var serializer = new DefaultCookieSerializer();
            serializer.setUseBase64Encoding(false);
            var resolver = new CookieHttpSessionIdResolver();
            resolver.setCookieSerializer(serializer);
            filter.setHttpSessionIdResolver(resolver);
            var request = new MockHttpServletRequest("GET", "/api/notifications/stream");
            request.setCookies(new Cookie("SESSION", session.getId()));
            try {
                filter.doFilter(request, new MockHttpServletResponse(), (incoming, outgoing) -> {
                    assertThat(((HttpServletRequest) incoming).getSession(false)).isNotNull();
                    outgoing.flushBuffer(); // The SSE ready flush saves the current session.
                    p.strings.expire(key, Duration.ofMillis(200));
                    // The filter's finally block must leave this short expiry unchanged.
                });
            }
            catch (Exception error) { throw new AssertionError(error); }
            assertThat(p.strings.getExpire(key, TimeUnit.MILLISECONDS)).isLessThanOrEqualTo(200L);
            await().atMost(Duration.ofSeconds(3)).until(() -> !p.strings.hasKey(key));
            assertThat(p.b.findById(session.getId())).isNull();
        });
    }

    @Test
    void cleansExpiredSnapshotsAndSupportsExplicitNonExpiringSessions() {
        repositories(p -> {
            var session = p.a.createSession();
            p.a.save(session);
            String key = p.prefix + session.getId();
            p.encoded.opsForHash().put(key, "lastAccessedTime", Instant.now().minusSeconds(300).toEpochMilli());
            assertThat(p.b.findById(session.getId())).isNull();
            assertThat(p.strings.hasKey(key)).isFalse();
            var permanent = p.a.createSession();
            permanent.setMaxInactiveInterval(Duration.ofSeconds(-1));
            p.a.save(permanent);
            assertThat(p.strings.getExpire(p.prefix + permanent.getId())).isEqualTo(-1L);
            assertThat(p.b.findById(permanent.getId())).isNotNull();
        });
    }
}
