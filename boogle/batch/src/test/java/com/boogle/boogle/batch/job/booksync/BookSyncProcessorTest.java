package com.boogle.boogle.batch.job.booksync;

import com.boogle.boogle.book.domain.Book;
import com.boogle.boogle.book.domain.Category;
import com.boogle.boogle.book.domain.document.BookDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class BookSyncProcessorTest {

    private final BookSyncProcessor processor = new BookSyncProcessor();

    @Test
    @DisplayName("상품명을 본제목과 부제로 나눠 담고, 화면용 제목과 초성은 상품명 전체로 만든다")
    void splits_title_into_main_title_and_subtitle() throws Exception {
        BookDocument document = processor.process(book("소년이 온다 - 2024 노벨문학상 수상작가"));

        assertThat(document.getTitle()).isEqualTo("소년이 온다 - 2024 노벨문학상 수상작가");
        assertThat(document.getMainTitle()).isEqualTo("소년이 온다");
        assertThat(document.getSubtitle()).isEqualTo("2024 노벨문학상 수상작가");
        assertThat(document.getTitleChosung()).startsWith("ㅅㄴㅇ ㅇㄷ - ");
    }

    @Test
    @DisplayName("부제가 없으면 본제목은 상품명 전체이고 부제는 비어 있다")
    void keeps_whole_title_when_there_is_no_subtitle() throws Exception {
        BookDocument document = processor.process(book("채식주의자"));

        assertThat(document.getMainTitle()).isEqualTo("채식주의자");
        assertThat(document.getSubtitle()).isNull();
    }

    private Book book(String title) {
        Category category = Category.createCategory(1, "국내도서>소설/시/희곡>한국소설");
        Book book = new Book(category, title, "9788936434120", "한강 (지은이)", "창비", "2014-05-19",
                "설명", 15000, "DOMESTIC", null, null, null);
        ReflectionTestUtils.setField(book, "id", 1L);
        return book;
    }
}
