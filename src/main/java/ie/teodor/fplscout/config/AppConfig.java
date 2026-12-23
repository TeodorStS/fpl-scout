package ie.teodor.fplscout.config;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import ie.teodor.fplscout.fplclient.FplClientProperties;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(FplClientProperties.class)
public class AppConfig {

    /** Code asks this clock for the time, so tests can hand it a fixed one. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
