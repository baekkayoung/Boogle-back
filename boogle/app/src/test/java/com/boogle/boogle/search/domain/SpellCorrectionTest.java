package com.boogle.boogle.search.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpellCorrectionTest {

    // Elasticsearch는 자모로 풀린(NFD) 글을 돌려준다
    private static String nfd(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD);
    }

    private static SpellCorrection.Word word(String text, String shortFix, String longFix) {
        return new SpellCorrection.Word(nfd(text), shortFix == null ? null : nfd(shortFix), longFix == null ? null : nfd(longFix));
    }

    @Test
    @DisplayName("긴 단어용 제안이 있으면 그것을 쓰고, 자모를 음절로 붙인다")
    void long_fix_first_and_recomposed() {
        var result = SpellCorrection.correct("채식쥬의지", List.of(word("채식쥬의지", null, "채식주의자")));

        assertThat(result).contains("채식주의자");
    }

    @Test
    @DisplayName("긴 단어용 제안이 없으면 짧은 제안을 쓴다")
    void short_fix_when_no_long_fix() {
        var result = SpellCorrection.correct("피쟈", List.of(word("피쟈", "피자", null)));

        assertThat(result).contains("피자");
    }

    @Test
    @DisplayName("제안이 없는 단어는 원래 단어를 음절로 붙여 그대로 둔다")
    void keeps_word_without_fix() {
        var result = SpellCorrection.correct("미음받을 용기",
                List.of(word("미음받을", "미움받을", "미움받을"), word("용기", null, null)));

        assertThat(result).contains("미움받을 용기");
    }

    @Test
    @DisplayName("바뀐 단어가 없으면 교정어가 없다")
    void empty_when_nothing_changed() {
        var result = SpellCorrection.correct("셔츠", List.of(word("셔츠", null, null)));

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("교정 결과가 검색어와 같으면 교정어가 없다")
    void empty_when_same_as_keyword() {
        var result = SpellCorrection.correct("경제", List.of(word("경제", "경제", null)));

        assertThat(result).isEmpty();
    }
}
