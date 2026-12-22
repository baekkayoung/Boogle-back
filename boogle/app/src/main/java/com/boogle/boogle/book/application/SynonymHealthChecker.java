package com.boogle.boogle.book.application;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.synonyms.SynonymRuleRead;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * ES 동의어가 실제로 적용되고 있는지 주기적으로 확인하고, 꺼져 있으면 검색 분석기를 다시 읽힌다.
 * - ES를 다시 켤 때 책 인덱스가 동의어 세트를 저장하는 시스템 인덱스(.synonyms)보다 먼저 열리면 동의어를 못 읽는다.
 *   필터가 updateable이라 lenient가 기본으로 켜져 있어, ES는 오류 없이 로그만 남기고 빈 동의어로 검색한다.
 * - 동의어가 적용되면 분석 결과에 SYNONYM 종류의 단어가 생긴다. 규칙의 첫 단어를 분석해 그것이 없으면 다시 읽는다.
 * - lenient를 끄면 인덱스가 검색 불가(RED)가 되었다가 ES 재시도로 살아나서, 검색을 막지 않는 이 방법을 쓴다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "true")
public class SynonymHealthChecker {

    static final String SEARCH_ANALYZER = "korean_nori_search_analyzer";   // settings.json에서 동의어 필터를 쓰는 분석기
    private static final String SYNONYM_TOKEN_TYPE = "SYNONYM";

    private static final Logger log = LoggerFactory.getLogger(SynonymHealthChecker.class);
    private static final Logger errorLogger = LoggerFactory.getLogger("ERROR_LOG");

    private final ElasticsearchClient client;

    public enum Result {
        NO_RULES,        // 확인할 규칙이 없음
        OK,              // 동의어가 적용되고 있음
        RELOADED,        // 꺼져 있어서 다시 읽혔고, 이제 적용됨
        RELOAD_FAILED,   // 다시 읽혀도 적용되지 않음
        CHECK_FAILED     // ES 오류 등으로 확인하지 못함
    }

    // 앱 시작 직후 한 번, 그 뒤 일정 간격으로 확인한다
    @Scheduled(initialDelayString = "${search.synonym-check.initial-delay:0s}",
            fixedDelayString = "${search.synonym-check.interval:60s}")
    public void scheduledCheck() {
        check();
    }

    public Result check() {
        try {
            Optional<String> term = firstTerm();
            if (term.isEmpty()) return Result.NO_RULES;
            if (synonymApplied(term.get())) return Result.OK;

            client.indices().reloadSearchAnalyzers(r -> r.index(SynonymEsImpl.INDEX));
            if (synonymApplied(term.get())) {
                log.warn("event=SYNONYM_RELOADED index={} term={}", SynonymEsImpl.INDEX, term.get());
                return Result.RELOADED;
            }
            errorLogger.error("event=SYNONYM_RELOAD_FAIL index={} term={}", SynonymEsImpl.INDEX, term.get());
            return Result.RELOAD_FAILED;
        } catch (Exception e) {
            // ES가 꺼져 있어도 앱과 다음 확인에 영향이 없도록 로그만 남긴다
            errorLogger.error("event=SYNONYM_CHECK_FAIL message={}", e.getMessage());
            return Result.CHECK_FAILED;
        }
    }

    // 동의어 세트의 첫 규칙에서 첫 단어 (예: "java, 자바, 쟈바" → java, "리엑트 => 리액트" → 리엑트)
    private Optional<String> firstTerm() throws IOException {
        List<SynonymRuleRead> rules;
        try {
            rules = client.synonyms().getSynonym(g -> g.id(SynonymEsImpl.SET_ID).size(1)).synonymsSet();
        } catch (ElasticsearchException e) {
            if (e.status() == 404) return Optional.empty();   // 세트가 아직 없음 (SynonymSetInitializer가 만든다)
            throw e;
        }
        if (rules.isEmpty()) return Optional.empty();
        return Arrays.stream(rules.get(0).synonyms().split("=>|,"))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .findFirst();
    }

    private boolean synonymApplied(String term) throws IOException {
        return client.indices()
                .analyze(a -> a.index(SynonymEsImpl.INDEX).analyzer(SEARCH_ANALYZER).text(term))
                .tokens().stream()
                .anyMatch(token -> SYNONYM_TOKEN_TYPE.equals(token.type()));
    }
}
