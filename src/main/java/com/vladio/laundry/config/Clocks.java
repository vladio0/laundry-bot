package com.vladio.laundry.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class Clocks {

    /** Injected everywhere "now" matters, so tests can freeze time. */
    @Bean
    public Clock clock(LaundryProperties props) {
        return Clock.system(props.timezone());
    }
}
