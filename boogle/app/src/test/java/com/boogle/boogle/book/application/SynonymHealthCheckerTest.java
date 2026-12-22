package com.boogle.boogle.book.application;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
import co.elastic.clients.elasticsearch.indices.AnalyzeResponse;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import co.elastic.clients.elasticsearch.synonyms.ElasticsearchSynonymsClient;
import co.elastic.clients.elasticsearch.synonyms.GetSynonymResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class SynonymHealthCheckerTest {

    @Mock
    private ElasticsearchClient client;

    @Mock
    private ElasticsearchSynonymsClient synonyms;

    @Mock
    private ElasticsearchIndicesClient indices;

    private SynonymHealthChecker checker;

    @BeforeEach
    void setUp() {
        lenient().when(client.synonyms()).thenReturn(synonyms);
        lenient().when(client.indices()).thenReturn(indices);
        checker = new SynonymHealthChecker(client);
    }

    @Test
    @DisplayName("분석 결과에 동의어 단어가 있으면 다시 읽지 않는다")
    void ok_when_synonyms_applied() throws Exception {
        givenFirstRule("java, 자바, 쟈바");
        when(indices.analyze(any(Function.class))).thenReturn(applied());

        assertThat(checker.check()).isEqualTo(SynonymHealthChecker.Result.OK);
        verify(indices, never()).reloadSearchAnalyzers(any(Function.class));
    }

    @Test
    @DisplayName("동의어가 꺼져 있으면 검색 분석기를 다시 읽히고, 다시 확인해서 적용되면 RELOADED")
    void reload_when_synonyms_missing() throws Exception {
        givenFirstRule("리엑트 => 리액트");
        when(indices.analyze(any(Function.class))).thenReturn(notApplied(), applied());

        assertThat(checker.check()).isEqualTo(SynonymHealthChecker.Result.RELOADED);
        verify(indices).reloadSearchAnalyzers(any(Function.class));
    }

    @Test
    @DisplayName("다시 읽혀도 동의어가 적용되지 않으면 RELOAD_FAILED")
    void reload_failed() throws Exception {
        givenFirstRule("java, 자바");
        when(indices.analyze(any(Function.class))).thenReturn(notApplied(), notApplied());

        assertThat(checker.check()).isEqualTo(SynonymHealthChecker.Result.RELOAD_FAILED);
    }

    @Test
    @DisplayName("규칙이 없거나 세트가 아직 없으면 아무것도 하지 않는다")
    void no_rules() throws Exception {
        when(synonyms.getSynonym(any(Function.class)))
                .thenReturn(GetSynonymResponse.of(r -> r.count(0).synonymsSet(java.util.List.of())))
                .thenThrow(esError(404));

        assertThat(checker.check()).isEqualTo(SynonymHealthChecker.Result.NO_RULES);
        assertThat(checker.check()).isEqualTo(SynonymHealthChecker.Result.NO_RULES);
        verify(indices, never()).analyze(any(Function.class));
    }

    @Test
    @DisplayName("ES에 연결하지 못해도 예외를 밖으로 던지지 않는다")
    void es_unavailable() throws Exception {
        when(synonyms.getSynonym(any(Function.class))).thenThrow(new IOException("Connection refused"));

        assertThat(checker.check()).isEqualTo(SynonymHealthChecker.Result.CHECK_FAILED);
    }

    private void givenFirstRule(String rule) throws IOException {
        when(synonyms.getSynonym(any(Function.class)))
                .thenReturn(GetSynonymResponse.of(r -> r.count(1).synonymsSet(s -> s.id("rule").synonyms(rule))));
    }

    // 실제 ES의 _analyze 결과 모양: 동의어가 적용되면 type이 SYNONYM인 단어가 함께 나온다
    private AnalyzeResponse applied() {
        return AnalyzeResponse.of(r -> r
                .tokens(t -> t.token("자바").type("SYNONYM").startOffset(0).endOffset(4).position(0))
                .tokens(t -> t.token("java").type("word").startOffset(0).endOffset(4).position(0)));
    }

    private AnalyzeResponse notApplied() {
        return AnalyzeResponse.of(r -> r
                .tokens(t -> t.token("java").type("word").startOffset(0).endOffset(4).position(0)));
    }

    private ElasticsearchException esError(int status) {
        return new ElasticsearchException("synonyms", ErrorResponse.of(e -> e
                .status(status)
                .error(c -> c.type("resource_not_found_exception").reason("not found"))));
    }
}
