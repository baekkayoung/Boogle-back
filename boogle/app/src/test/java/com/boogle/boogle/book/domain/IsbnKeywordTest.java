package com.boogle.boogle.book.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IsbnKeywordTest {

    @Test
    @DisplayName("숫자 13자리는 그대로 ISBN이다")
    void thirteen_digits() {
        assertThat(IsbnKeyword.parse("9788936434120")).contains("9788936434120");
    }

    @Test
    @DisplayName("하이픈과 공백은 지운다")
    void removes_hyphens_and_spaces() {
        assertThat(IsbnKeyword.parse("978-89-364-3412-0")).contains("9788936434120");
        assertThat(IsbnKeyword.parse(" 978 89 364 3412 0 ")).contains("9788936434120");
    }

    @Test
    @DisplayName("잡지·음반 바코드처럼 978/979가 아닌 13자리도 알라딘 isbn13 값이므로 그대로 쓴다")
    void other_barcodes() {
        assertThat(IsbnKeyword.parse("9772508454005")).contains("9772508454005");
    }

    @Test
    @DisplayName("검증 숫자가 맞는 10자리 ISBN은 13자리로 바꾼다")
    void converts_isbn10() {
        assertThat(IsbnKeyword.parse("8936434128")).contains("9788936434120");
        assertThat(IsbnKeyword.parse("89-364-3412-8")).contains("9788936434120");
    }

    @Test
    @DisplayName("마지막 글자가 X인 10자리 ISBN도 바꾼다 (소문자 x 포함)")
    void converts_isbn10_ending_with_x() {
        assertThat(IsbnKeyword.parse("080442957X")).contains("9780804429573");
        assertThat(IsbnKeyword.parse("080442957x")).contains("9780804429573");
    }

    @Test
    @DisplayName("검증 숫자가 틀린 10자리는 ISBN이 아니다")
    void rejects_invalid_isbn10() {
        assertThat(IsbnKeyword.parse("8936434129")).isEmpty();
    }

    @Test
    @DisplayName("자릿수가 다르거나 글자가 섞이면 ISBN이 아니다")
    void rejects_non_isbn() {
        assertThat(IsbnKeyword.parse("978893643412")).isEmpty();
        assertThat(IsbnKeyword.parse("97889364341201")).isEmpty();
        assertThat(IsbnKeyword.parse("1984")).isEmpty();
        assertThat(IsbnKeyword.parse("자바의 정석")).isEmpty();
        assertThat(IsbnKeyword.parse("X804429570")).isEmpty();
        assertThat(IsbnKeyword.parse(null)).isEmpty();
    }
}
