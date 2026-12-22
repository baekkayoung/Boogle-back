package com.boogle.boogle.search.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// 넓히는 뜻은 ES synonym_graph와 같게 한다 (실제 ES에서 "알파, 베타 => 감마"의 알파 → 감마만 나오는 것을 확인)
class SynonymDictionaryTest {

    @Test
    @DisplayName("같은 뜻 규칙은 묶음의 어느 단어로 검색해도 묶음 전체로 넓힌다")
    void equivalent_rule_expands_to_all_terms() {
        SynonymDictionary dictionary = SynonymDictionary.of(List.of("java, 자바, 쟈바"));

        assertThat(dictionary.expand("쟈바")).containsExactly("java", "자바", "쟈바");
        assertThat(dictionary.expand("java")).containsExactly("java", "자바", "쟈바");
    }

    @Test
    @DisplayName("대소문자를 구분하지 않는다")
    void ignores_case() {
        SynonymDictionary dictionary = SynonymDictionary.of(List.of("Java, 자바"));

        assertThat(dictionary.expand("JAVA")).containsExactly("java", "자바");
    }

    @Test
    @DisplayName("한쪽 규칙은 왼쪽 단어를 오른쪽 단어로 바꾸고(원래 단어는 빼고), 오른쪽 단어는 그대로 둔다")
    void explicit_rule_replaces_left_terms_only() {
        SynonymDictionary dictionary = SynonymDictionary.of(List.of("리엑트, 리악트 => 리액트"));

        assertThat(dictionary.expand("리엑트")).containsExactly("리액트");
        assertThat(dictionary.expand("리악트")).containsExactly("리액트");
        assertThat(dictionary.expand("리액트")).containsExactly("리액트");
    }

    @Test
    @DisplayName("오른쪽 단어가 여러 개거나 띄어쓰기가 있어도 그대로 넓힌다")
    void explicit_rule_with_multi_word_targets() {
        SynonymDictionary dictionary = SynonymDictionary.of(List.of("hp => 해리 포터, harry potter"));

        assertThat(dictionary.expand("hp")).containsExactly("해리 포터", "harry potter");
    }

    @Test
    @DisplayName("여러 규칙에 같은 단어가 있으면 모두 합친다")
    void merges_rules_with_same_term() {
        SynonymDictionary dictionary = SynonymDictionary.of(List.of("js, 자바스크립트", "자바스크립트, javascript"));

        assertThat(dictionary.expand("자바스크립트")).containsExactly("js", "자바스크립트", "javascript");
    }

    @Test
    @DisplayName("규칙이 없는 단어는 그 단어(소문자)만 돌려준다")
    void word_without_rule() {
        assertThat(SynonymDictionary.of(List.of("java, 자바")).expand("Python")).containsExactly("python");
        assertThat(SynonymDictionary.empty().expand("자바")).containsExactly("자바");
    }
}
