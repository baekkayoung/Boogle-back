package com.boogle.boogle.book.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// 기대값은 알라딘 상품 페이지의 본제목·부제를 그대로 옮긴 것이다
class BookTitleTest {

    @Test
    @DisplayName("\" - \"가 하나면 앞은 본제목, 뒤는 부제다")
    void one_separator() {
        assertThat(BookTitle.split("소년이 온다 - 2024 노벨문학상 수상작가"))
                .isEqualTo(new BookTitle("소년이 온다", "2024 노벨문학상 수상작가"));
        assertThat(BookTitle.split("Human Acts (Paperback) - 2024 노벨문학상 수상작가 한강『소년이 온다』영문판"))
                .isEqualTo(new BookTitle("Human Acts (Paperback)", "2024 노벨문학상 수상작가 한강『소년이 온다』영문판"));
    }

    @Test
    @DisplayName("\" - \"가 없으면 전체가 본제목이고 부제는 없다")
    void no_separator() {
        assertThat(BookTitle.split("채식주의자")).isEqualTo(new BookTitle("채식주의자", null));
        assertThat(BookTitle.split("1984 Nineteen Eighty-Four")).isEqualTo(new BookTitle("1984 Nineteen Eighty-Four", null));
    }

    @Test
    @DisplayName("본제목에 \" - \"가 있으면 마지막 \" - \"에서 나눈다 (세트, 판형)")
    void last_separator() {
        assertThat(BookTitle.split("경도를 기다리며 1~2 세트 - 전2권 - 유영아 대본집"))
                .isEqualTo(new BookTitle("경도를 기다리며 1~2 세트 - 전2권", "유영아 대본집"));
        assertThat(BookTitle.split("Harry Potter and the Philosopher's Stone - Gryffindor Edition (Hardcover, 영국판) - 해리 포터와 마법사의 돌"))
                .isEqualTo(new BookTitle("Harry Potter and the Philosopher's Stone - Gryffindor Edition (Hardcover, 영국판)", "해리 포터와 마법사의 돌"));
    }

    @Test
    @DisplayName("따옴표·괄호 안의 \" - \"는 건너뛴다")
    void skips_separator_inside_quotes() {
        assertThat(BookTitle.split("The Anxious Generation (Hardcover) - 『불안 세대 - 디지털 세계는 우리 아이들을 어떻게 병들게 하는가』원서"))
                .isEqualTo(new BookTitle("The Anxious Generation (Hardcover)", "『불안 세대 - 디지털 세계는 우리 아이들을 어떻게 병들게 하는가』원서"));
        assertThat(BookTitle.split("The Body: A Guide for Occupants (Hardcover) - '바디 - 우리 몸 안내서' 원서"))
                .isEqualTo(new BookTitle("The Body: A Guide for Occupants (Hardcover)", "'바디 - 우리 몸 안내서' 원서"));
    }

    @Test
    @DisplayName("따옴표 없이 부제 안에 \" - \"가 있으면 잘못 나뉜다 (알려진 한계)")
    void known_limit() {
        // 알라딘: 본제목 "Best Phonics 5 : Workbook (Paperback)", 부제 "Double - Letter Vowels"
        assertThat(BookTitle.split("Best Phonics 5 : Workbook (Paperback) - Double - Letter Vowels"))
                .isEqualTo(new BookTitle("Best Phonics 5 : Workbook (Paperback) - Double", "Letter Vowels"));
    }

    @Test
    @DisplayName("빈 값")
    void null_title() {
        assertThat(BookTitle.split(null)).isEqualTo(new BookTitle(null, null));
    }
}
