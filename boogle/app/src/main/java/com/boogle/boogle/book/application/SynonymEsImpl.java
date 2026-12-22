package com.boogle.boogle.book.application;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.synonyms.SynonymRule;
import com.boogle.boogle.admin.api.dto.SynonymRuleResponse;
import com.boogle.boogle.search.domain.SynonymRuleFormat;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 검색 동의어 관리 (Elasticsearch 동의어 세트)
 * - 동의어는 파일이 아니라 ES 안의 동의어 세트에 저장한다.
 * - 규칙을 바꾸면 ES가 이 세트를 쓰는 검색 분석기를 자동으로 다시 읽어, 재시작·재색인 없이 바로 반영된다.
 * - 세트가 없을 때만 elasticsearch/synonyms.txt로 초기값을 만든다.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "true")
public class SynonymEsImpl implements SynonymService {

    public static final String SET_ID = "boogle-synonyms";   // settings.json의 synonyms_set과 같아야 함
    static final String SEED_PATH = "elasticsearch/synonyms.txt";
    static final String INDEX = "books";   // 앱이 검색하는 인덱스(또는 별칭) 이름
    private static final int MAX_RULES = 10_000;

    private static final Logger errorLogger = LoggerFactory.getLogger("ERROR_LOG");

    private final ElasticsearchClient client;

    // 세트가 없으면 초기값 파일로 만든다. 있으면 그대로 둔다(운영 중 바꾼 동의어를 덮어쓰지 않음).
    @Override
    public boolean createIfAbsent() throws IOException {
        if (exists()) return false;
        List<SynonymRule> seed = readSeed(SEED_PATH).stream()
                .map(rule -> SynonymRule.of(r -> r.id(rule.id()).synonyms(rule.synonyms())))
                .toList();
        client.synonyms().putSynonym(p -> p.id(SET_ID).synonymsSet(seed));
        return true;
    }

    @Override
    public List<SynonymRuleResponse> findAll() throws IOException {
        return client.synonyms().getSynonym(g -> g.id(SET_ID).size(MAX_RULES))
                .synonymsSet().stream()
                .map(rule -> new SynonymRuleResponse(rule.id(), rule.synonyms()))
                .toList();
    }

    // 규칙 추가·수정. 예) ruleId "react", synonyms "react, 리액트, 리엑트"
    @Override
    public void save(String ruleId, String synonyms) throws IOException {
        SynonymRuleFormat.validateRuleId(ruleId);
        SynonymRuleFormat.validateSynonyms(synonyms);
        try {
            client.synonyms().putSynonymRule(p -> p.setId(SET_ID).ruleId(ruleId).synonyms(synonyms.trim()));
        } catch (ElasticsearchException e) {
            throw rejected(e);   // 예) 동의어 문법 오류
        }
        clearRequestCache();
    }

    @Override
    public void delete(String ruleId) throws IOException {
        SynonymRuleFormat.validateRuleId(ruleId);
        try {
            client.synonyms().deleteSynonymRule(d -> d.setId(SET_ID).ruleId(ruleId));
        } catch (ElasticsearchException e) {
            throw rejected(e);   // 예) 없는 규칙
        }
        clearRequestCache();
    }

    // 초기값 파일 읽기 (DB 동의어도 같은 파일을 쓴다)
    static List<SynonymRuleFormat.Rule> readSeed(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return SynonymRuleFormat.parseSeed(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private boolean exists() throws IOException {
        try {
            client.synonyms().getSynonym(g -> g.id(SET_ID).size(1));
            return true;
        } catch (ElasticsearchException e) {
            if (e.status() == 404) return false;
            throw e;
        }
    }

    // 건수만 세는 검색(size 0)은 결과가 캐시되어, 동의어를 바꿔도 다음 refresh 전까지 이전 결과가 나올 수 있음
    private void clearRequestCache() {
        try {
            client.indices().clearCache(c -> c.index(INDEX).request(true));
        } catch (IOException | ElasticsearchException e) {
            errorLogger.error("event=SYNONYM_CACHE_CLEAR_FAIL message={}", e.getMessage());
        }
    }

    // ES가 요청을 거절한 경우(4xx)는 잘못된 입력(400)으로, 나머지는 그대로 서버 오류로
    private RuntimeException rejected(ElasticsearchException e) {
        if (e.status() >= 400 && e.status() < 500) {
            return new IllegalArgumentException("동의어 규칙을 처리할 수 없습니다: " + e.error().reason());
        }
        return e;
    }
}
