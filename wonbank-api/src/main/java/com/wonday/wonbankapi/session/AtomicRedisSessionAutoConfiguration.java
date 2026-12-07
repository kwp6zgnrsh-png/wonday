package com.wonday.wonbankapi.session;

import java.time.Duration;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.session.SessionRepository;
import org.springframework.session.config.annotation.web.http.EnableSpringHttpSession;

/** Keep Boot's filter/cookie configuration; only replace the default Redis repository. */
@AutoConfiguration(afterName = "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
    beforeName = "org.springframework.boot.session.data.redis.autoconfigure.SessionDataRedisAutoConfiguration")
@EnableSpringHttpSession
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(RedisConnectionFactory.class)
@ConditionalOnMissingBean(SessionRepository.class)
public class AtomicRedisSessionAutoConfiguration {
    @Bean
    AtomicRedisSessionRepository sessionRepository(RedisConnectionFactory connections, Environment environment,
            @Qualifier("springSessionDefaultRedisSerializer") ObjectProvider<RedisSerializer<Object>> serializers) {
        RedisSerializer<Object> values = serializers.getIfAvailable(() ->
            new JdkSerializationRedisSerializer(AtomicRedisSessionAutoConfiguration.class.getClassLoader()));
        RedisTemplate<String, Object> redis = new RedisTemplate<>();
        redis.setConnectionFactory(connections);
        redis.setKeySerializer(StringRedisSerializer.UTF_8);
        redis.setHashKeySerializer(StringRedisSerializer.UTF_8);
        redis.setValueSerializer(values);
        redis.setHashValueSerializer(values);
        redis.afterPropertiesSet();
        String namespace = environment.getProperty("spring.session.data.redis.namespace", "spring:session");
        Duration timeout = DurationStyle.detectAndParse(environment.getProperty("spring.session.timeout",
            environment.getProperty("server.servlet.session.timeout", "30m")));
        return new AtomicRedisSessionRepository(redis, values, namespace, timeout);
    }
}
