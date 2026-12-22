package com.boogle.boogle.book.application;

import com.boogle.boogle.book.api.dto.BookSearchListResponse;
import com.boogle.boogle.book.api.dto.BookSearchRequest;
import com.boogle.boogle.book.domain.Book;
import com.boogle.boogle.book.domain.Category;
import com.boogle.boogle.book.infra.BookRepository;
import com.boogle.boogle.search.application.LowQualityKeywordDailyService;
import com.boogle.boogle.search.domain.SynonymDictionary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookSearchDbImplTest {

    @Mock
    private BookRepository bookRepository;

    @Mock
    private LowQualityKeywordDailyService lowQualityKeywordDailyService;

    @Mock
    private SynonymDbImpl synonymDb;

    @InjectMocks
    private BookSearchDbImpl bookSearchDb;

    @Test
    @DisplayName("검색 결과가 있으면 totalCount에 전체 건수를, originalKeyword에 검색어를 담는다")
    void search_returns_total_count_and_keyword() {
        List<Book> books = books(9);
        when(bookRepository.searchBooks(any(BookSearchRequest.class), any(Pageable.class), any()))
                .thenReturn(new PageImpl<>(books, PageRequest.of(0, 15), 9));

        BookSearchListResponse response = bookSearchDb.search(request(" 자바 ", 0, 15));

        assertThat(response.totalCount()).isEqualTo(9);
        assertThat(response.originalKeyword()).isEqualTo("자바");
        assertThat(response.page().getContent()).hasSize(9);
    }

    @Test
    @DisplayName("한 페이지만 가져와도 totalCount는 그 페이지 건수가 아니라 전체 건수다")
    void search_returns_total_count_of_all_pages() {
        List<Book> firstPage = books(15);
        when(bookRepository.searchBooks(any(BookSearchRequest.class), any(Pageable.class), any()))
                .thenReturn(new PageImpl<>(firstPage, PageRequest.of(0, 15), 40));

        BookSearchListResponse response = bookSearchDb.search(request("자바", 0, 15));

        assertThat(response.totalCount()).isEqualTo(40);
        assertThat(response.page().getContent()).hasSize(15);
        assertThat(response.page().getTotalPages()).isEqualTo(3);
    }

    @Test
    @DisplayName("ISBN으로 찾은 책이 없어도 실패어로 기록하지 않는다")
    void search_by_unknown_isbn_is_not_low_quality() {
        when(bookRepository.searchBooks(any(BookSearchRequest.class), any(Pageable.class), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 15), 0));

        bookSearchDb.search(request("9780000000002", 0, 15));

        verify(lowQualityKeywordDailyService, never()).recordLowQualityKeyword(any(), any());
    }

    @Test
    @DisplayName("ISBN이 아닌 검색어로 찾은 책이 없으면 실패어로 기록한다")
    void search_without_result_is_low_quality() {
        when(bookRepository.searchBooks(any(BookSearchRequest.class), any(Pageable.class), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 15), 0));

        bookSearchDb.search(request("asdf", 0, 15));

        verify(lowQualityKeywordDailyService).recordLowQualityKeyword("asdf", null);
    }

    @Test
    @DisplayName("검색할 때마다 동의어 규칙을 읽어 검색 조건에 넘긴다")
    void search_passes_current_synonyms() {
        SynonymDictionary synonyms = SynonymDictionary.of(List.of("java, 자바"));
        when(synonymDb.dictionary()).thenReturn(synonyms);
        when(bookRepository.searchBooks(any(BookSearchRequest.class), any(Pageable.class), any()))
                .thenReturn(new PageImpl<>(books(3), PageRequest.of(0, 15), 3));

        bookSearchDb.search(request("java", 0, 15));

        verify(bookRepository).searchBooks(any(BookSearchRequest.class), any(Pageable.class), eq(synonyms));
    }

    private BookSearchRequest request(String keyword, int page, int size) {
        return new BookSearchRequest(keyword, null, null, null, null, null, null, page, size, null);
    }

    private List<Book> books(int count) {
        Category category = Category.createCategory(1, "국내도서>컴퓨터/모바일>프로그래밍 언어>자바");
        return IntStream.rangeClosed(1, count)
                .mapToObj(i -> new Book(category, "자바 책 " + i, "97900000000" + i, "저자 " + i, "출판사",
                        "2026-01-01", "설명", 30000, "DOMESTIC", null, null, null))
                .toList();
    }
}
