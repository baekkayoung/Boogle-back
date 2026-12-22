package com.boogle.boogle.search.domain;

import com.boogle.boogle.search.domain.TypoCorrector.Candidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TypoCorrectorTest {

    // 제목 단어 목록 대신 쓰는 가짜 목록: 단어 → 책 수
    private static TypoCorrector.WordSource words(Map<String, Long> bookCounts) {
        return new TypoCorrector.WordSource() {
            @Override
            public boolean contains(String word) {
                return bookCounts.containsKey(word);
            }

            @Override
            public List<Candidate> similar(String jamo, int limit) {
                List<Candidate> candidates = new ArrayList<>();
                bookCounts.forEach((word, count) -> candidates.add(new Candidate(word, JamoUtil.decompose(word), count)));
                return candidates;
            }
        };
    }

    @Test
    @DisplayName("목록에 없는 단어는 자모 차이가 가장 작은 단어로 바꾼다")
    void correct_to_closest_word() {
        var words = words(Map.of("데미안", 8L, "에미야", 1L));

        assertThat(TypoCorrector.correct("데미얀", words)).contains("데미안");
    }

    @Test
    @DisplayName("맞게 쓴 단어와 한 글자 단어는 바꾸지 않고, 바뀐 단어가 없으면 교정어가 없다")
    void keep_known_words() {
        var words = words(Map.of("여행", 35L, "여자", 50L));

        assertThat(TypoCorrector.correct("여행", words)).isEmpty();
        assertThat(TypoCorrector.correct("여", words)).isEmpty();
    }

    @Test
    @DisplayName("여러 단어 중 틀린 단어만 바꾸고 단어 사이는 공백 하나로 잇는다")
    void correct_only_unknown_words() {
        var words = words(Map.of("미움받을", 5L, "용기", 30L, "용가리", 1L));

        assertThat(TypoCorrector.correct("미음받을  용기!", words)).contains("미움받을 용기");
    }

    @Test
    @DisplayName("자모 차이가 같으면 책이 많은 단어를 고른다")
    void prefer_more_books_on_tie() {
        var words = words(Map.of("경제", 33L, "경계", 5L));

        assertThat(TypoCorrector.correct("경졔", words)).contains("경제");
    }

    @Test
    @DisplayName("자모 차이가 한도를 넘으면 바꾸지 않는다 (자모 4개 이하는 1, 더 길면 2)")
    void respect_max_distance() {
        // asdf(자모 4개) → as: 차이 2라 바꾸지 않음
        assertThat(TypoCorrector.correct("asdf", words(Map.of("as", 7L)))).isEmpty();
        // 데이타베이스 → 데이터베이스: 차이 1
        assertThat(TypoCorrector.correct("데이타베이스", words(Map.of("데이터베이스", 1L)))).contains("데이터베이스");
        // 어린왕지 → 어린이: 차이 3이라 바꾸지 않음
        assertThat(TypoCorrector.correct("어린왕지", words(Map.of("어린이", 26L)))).isEmpty();
    }
}
