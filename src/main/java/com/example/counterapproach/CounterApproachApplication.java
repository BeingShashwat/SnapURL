package com.example.counterapproach;

import com.example.counterapproach.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class CounterApproachApplication {

	public static void main(String[] args) {
		SpringApplication.run(CounterApproachApplication.class, args);
	}

}
