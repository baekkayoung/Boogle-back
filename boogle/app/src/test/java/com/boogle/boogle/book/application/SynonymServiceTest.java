package com.boogle.boogle.book.application;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
import co.elastic.clients.elasticsearch.indices.ElasticsearchIndicesClient;
import co.elastic.clients.elasticsearch.synonyms.ElasticsearchSynonymsClient;
import co.elastic.clients.elasticsearch.synonyms.PutSynonymRequest;
import co.elastic.clients.elasticsearch.synonyms.SynonymRule;
import co.elastic.clients.util.ObjectBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SynonymServiceTest {

    @Mock
    private ElasticsearchClient client;

    @Mock
    private ElasticsearchSynonymsClient synonyms;

    @Mock
    private ElasticsearchIndicesClient indices;

    private SynonymService synonymService;

    @BeforeEach
    void setUp() {
        lenient().when(client.synonyms()).thenReturn(synonyms);
        lenient().when(client.indices()).thenReturn(indices);
        synonymService = new SynonymService(client);
    }

    @Test
    @DisplayName("동의어 세트가 없으면 synonyms.txt의 줄마다 규칙을 만들고, 첫 단어를 규칙 ID로 쓴다")
    @SuppressWarnings("unchecked")
    void create_set_from_seed_when_absent() throws Exception {
        when(synonyms.getSynonym(any(Function.class))).thenThrow(esError(404));

        boolean created = synonymService.createIfAbsent();

        ArgumentCaptor<Function<PutSynonymRequest.Builder, ObjectBuilder<PutSynonymRequest>>> captor = ArgumentCaptor.forClass(Function.class);
        verify(synonyms).putSynonym(captor.capture());
        PutSynonymRequest request = captor.getValue().apply(new PutSynonymRequest.Builder()).build();

        assertThat(created).isTrue();
        assertThat(request.id()).isEqualTo(SynonymService.SET_ID);
        assertThat(request.synonymsSet()).extracting(SynonymRule::id).containsExactly("java", "react", "python");
        assertThat(request.synonymsSet().get(1).synonyms()).isEqualTo("react, 리액트, 리악트, 리엑트");
    }

    @Test
    @DisplayName("동의어 세트가 이미 있으면 운영 중 바꾼 동의어를 덮어쓰지 않는다")
    @SuppressWarnings("unchecked")
    void keep_existing_set() throws Exception {
        boolean created = synonymService.createIfAbsent();

        assertThat(created).isFalse();
        verify(synonyms, never()).putSynonym(any(Function.class));
    }

    @Test
    @DisplayName("규칙 ID나 동의어 형식이 잘못되면 ES에 보내기 전에 400으로 막는다")
    void reject_invalid_rule_id() {
        assertThatThrownBy(() -> synonymService.save("리액트 규칙", "react, 리액트"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> synonymService.save("react", " "))
                .isInstanceOf(IllegalArgumentException.class);
        // ES는 받아들이지만 의미 없는 규칙
        assertThatThrownBy(() -> synonymService.save("react", "a =>"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> synonymService.save("react", "=> =>"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> synonymService.save("react", "react,"))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(client);
    }

    @Test
    @DisplayName("형식이 맞는 동의어는 앞뒤 공백을 빼고 저장하고, 캐시를 비운다")
    @SuppressWarnings("unchecked")
    void save_valid_rule() throws Exception {
        synonymService.save("spring", " spring, 스프링 ");
        synonymService.save("js", "자스 => 자바스크립트");

        verify(synonyms, times(2)).putSynonymRule(any(Function.class));
        verify(indices, times(2)).clearCache(any(Function.class));
    }

    @Test
    @DisplayName("ES가 규칙을 거절하면(문법 오류 등) 잘못된 입력으로 바꿔 던진다")
    @SuppressWarnings("unchecked")
    void convert_es_rejection_to_bad_request() throws Exception {
        when(synonyms.putSynonymRule(any(Function.class))).thenThrow(esError(400));

        assertThatThrownBy(() -> synonymService.save("react", "react => js"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("처리할 수 없습니다");
        verify(client, never()).indices();
    }

    private ElasticsearchException esError(int status) {
        return new ElasticsearchException("synonyms", ErrorResponse.of(e -> e
                .status(status)
                .error(c -> c.type("test").reason("status " + status))));
    }
}
