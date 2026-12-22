package com.boogle.boogle.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// ES 모드에서 동의어 적용 여부를 주기적으로 확인하기 위한 예약 작업 설정 (SynonymHealthChecker)
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "true")
public class SearchSchedulingConfig {
}
