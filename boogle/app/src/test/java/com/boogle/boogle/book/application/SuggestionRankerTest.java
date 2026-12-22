package com.boogle.boogle.book.application;

import com.boogle.boogle.book.api.dto.SuggestionResponse;
import com.boogle.boogle.book.application.SuggestionRanker.Candidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SuggestionRankerTest {

    @Test
    @DisplayName("제목에 검색어가 없고 저자에만 있으면 AUTHOR, 저자가 없으면 저자 미상")
    void type_and_unknown_author() {
        List<SuggestionResponse> result = SuggestionRanker.rank("한강", List.of(
                new Candidate("소년이 온다", "한강"),
                new Candidate("한강 산책", null)));

        assertThat(result).containsExactly(
                new SuggestionResponse("한강 산책", "저자 미상", "TITLE"),
                new SuggestionResponse("소년이 온다", "한강", "AUTHOR"));
    }

    @Test
    @DisplayName("제목이 검색어와 같으면 맨 앞, 나머지는 제목 → 저자 순이고 같은 종류는 후보 순서를 지킨다")
    void exact_title_first_then_title_then_author() {
        List<SuggestionResponse> result = SuggestionRanker.rank("데미안", List.of(
                new Candidate("헤세 전집", "데미안 연구회"),
                new Candidate("데미안 (특별판)", "헤르만 헤세"),
                new Candidate("Demian", "데미안"),
                new Candidate("데미안", "헤르만 헤세")));

        assertThat(result).extracting(SuggestionResponse::title)
                .containsExactly("데미안", "데미안 (특별판)", "헤세 전집", "Demian");
    }

    @Test
    @DisplayName("같은 제목·저자는 하나만 남기고 최대 10개다")
    void distinct_and_limit() {
        List<Candidate> candidates = new ArrayList<>();
        candidates.add(new Candidate("책 0", "작가"));
        for (int i = 0; i < 15; i++) candidates.add(new Candidate("책 " + i, "작가"));

        List<SuggestionResponse> result = SuggestionRanker.rank("책", candidates);

        assertThat(result).hasSize(10);
        assertThat(result).extracting(SuggestionResponse::title).startsWith("책 0", "책 1").doesNotHaveDuplicates();
    }
}
