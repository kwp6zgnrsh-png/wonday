package com.wonday.insurance.weather;

import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/** HTTP는 등록 후 즉시 반환한다. DB에 남은 수동 회차는 재시작 후에도 같은 키로 재개한다. */
@Component
@RequiredArgsConstructor
@Slf4j
class ManualWeatherBatchWorker {
    private final JdbcTemplate jdbc;
    private final WeatherDailyCollection collection;
    @Scheduled(fixedDelayString="${insurance.weather.manual.delay-ms:1000}", scheduler="manualWeatherTaskScheduler")
    public void resume() {
        for (LocalDate date : jdbc.query("""
            select m.run_date from weather_manual_run m
            where exists (select 1 from weather_daily_request r where r.run_date=m.run_date and r.finished_at is null)
            order by m.run_date limit 20
            """, (rs,i)->rs.getObject(1,LocalDate.class))) {
            try { collection.resumeDate(date); }
            catch (RuntimeException failure) { log.warn("Manual weather batch remains pending for {} ({})",date,failure.getClass().getSimpleName()); }
        }
    }
}
@Configuration(proxyBeanMethods=false)
class ManualWeatherSchedulingConfiguration {
    @Bean(defaultCandidate=false)
    ThreadPoolTaskScheduler manualWeatherTaskScheduler() {
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1); scheduler.setThreadNamePrefix("weather-manual-");
        return scheduler;
    }
}
