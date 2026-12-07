package com.wonday.verification;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import jakarta.servlet.Filter;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisKeyCommands;
import org.springframework.data.redis.connection.RedisScriptingCommands;
import org.springframework.session.web.http.SessionRepositoryFilter;

/** Verification-only classpath helper. Never packaged into any production API JAR. */
public final class SessionRaceInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final ThreadLocal<Gate> REQUEST = new ThreadLocal<>();

    @Override
    public void initialize(ConfigurableApplicationContext application) {
        GenericApplicationContext context = (GenericApplicationContext) application;
        context.registerBean("redisSaveRaceConnections", BeanPostProcessor.class, () -> new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String name) {
                if (!(bean instanceof RedisConnectionFactory factory)) return bean;
                return Proxy.newProxyInstance(getClass().getClassLoader(), factory instanceof ReactiveRedisConnectionFactory
                        ? new Class<?>[]{RedisConnectionFactory.class, ReactiveRedisConnectionFactory.class}
                        : new Class<?>[]{RedisConnectionFactory.class},
                    (proxy, method, args) -> {
                        Object result = invoke(factory, method, args);
                        if (method.getName().equals("getConnection")) return connection((RedisConnection) result, factory);
                        return result;
                    });
            }
        });
        context.registerBean("redisSaveRaceRequest", FilterRegistrationBean.class, () -> {
            Filter filter = (request, response, chain) -> {
                String id = ((jakarta.servlet.http.HttpServletRequest) request).getHeader("X-Redis-Save-Race");
                if (id != null && id.matches("[a-z0-9-]{1,80}")) REQUEST.set(new Gate(id));
                try { chain.doFilter(request, response); }
                finally { REQUEST.remove(); }
            };
            FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>(filter);
            registration.setOrder(SessionRepositoryFilter.DEFAULT_ORDER - 1);
            return registration;
        });
    }

    private static Object connection(RedisConnection target, RedisConnectionFactory factory) {
        return Proxy.newProxyInstance(SessionRaceInitializer.class.getClassLoader(), new Class<?>[]{RedisConnection.class},
            (proxy, method, args) -> {
                Object result = intercept(target, method, args, factory);
                if (method.getName().equals("keyCommands"))
                    return commands(result, RedisKeyCommands.class, factory);
                if (method.getName().equals("scriptingCommands"))
                    return commands(result, RedisScriptingCommands.class, factory);
                return result;
            });
    }

    private static Object commands(Object target, Class<?> type, RedisConnectionFactory factory) {
        return Proxy.newProxyInstance(SessionRaceInitializer.class.getClassLoader(), new Class<?>[]{type},
            (proxy, method, args) -> intercept(target, method, args, factory));
    }

    private static Object intercept(Object target, Method method, Object[] args,
            RedisConnectionFactory factory) throws Throwable {
        Gate gate = REQUEST.get();
        // Fixed repository: stop immediately before the atomic save.
        if (gate != null && method.getName().equals("eval") && args != null && args.length > 3
                && sessionKey(args[3])) gate.pause(factory);
        Object result = invoke(target, method, args);
        // Original repository: RedisTemplate calls connection.exists directly.
        if (gate != null && method.getName().equals("exists") && args != null && sessionKey(args[0])
                && (Boolean.TRUE.equals(result) || result instanceof Number n && n.longValue() > 0))
            gate.pause(factory);
        return result;
    }

    private static boolean sessionKey(Object argument) {
        if (argument instanceof byte[] key) {
            String value = new String(key, StandardCharsets.UTF_8);
            return value.startsWith("wonday:session:") && value.contains(":sessions:");
        }
        if (argument instanceof byte[][] values && values.length > 0) return sessionKey(values[0]);
        return false;
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try { return method.invoke(target, args); }
        catch (InvocationTargetException wrapped) { throw wrapped.getCause(); }
    }

    private static final class Gate {
        private final String id;
        private boolean used;
        private Gate(String id) { this.id = id; }
        private void pause(RedisConnectionFactory factory) throws InterruptedException {
            if (this.used) return;
            this.used = true;
            String prefix = "wonday:verification:save-race:" + this.id;
            try (RedisConnection control = factory.getConnection()) {
                control.stringCommands().setEx(bytes(prefix + ":paused"), 40, bytes("1"));
                long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
                while (control.stringCommands().get(bytes(prefix + ":release")) == null) {
                    if (System.nanoTime() > deadline) throw new IllegalStateException("Verification save gate timed out");
                    Thread.sleep(20);
                }
            }
        }
    }

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
}
