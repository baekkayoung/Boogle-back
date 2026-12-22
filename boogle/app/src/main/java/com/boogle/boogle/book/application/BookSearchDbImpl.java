package com.boogle.boogle.book.application;

import com.boogle.boogle.book.api.dto.*;
import com.boogle.boogle.book.domain.Book;
import com.boogle.boogle.book.domain.IsbnKeyword;
import com.boogle.boogle.book.infra.BookRepository;
import com.boogle.boogle.search.application.LowQualityKeywordDailyService;
import com.boogle.boogle.search.domain.SynonymDictionary;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "false", matchIfMissing = true)
public class BookSearchDbImpl implements BookSearchService {

    private final BookRepository bookRepository;

    private final SynonymDbImpl synonymDb;

    private final LowQualityKeywordDailyService lowQualityKeywordDailyService;

    private static final Logger searchLogger = LoggerFactory.getLogger("SEARCH_FAILURE");

    @Override
    public BookSearchListResponse search(BookSearchRequest request) {

        PageRequest pageRequest = PageRequest.of(request.page(), request.size());
        String keyword = request.keyword().trim();
        // 동의어 규칙은 검색할 때마다 읽는다 (관리자가 바꾸면 바로 반영)
        SynonymDictionary synonyms = synonymDb.dictionary();
        Page<Book> bookPage = bookRepository.searchBooks(request, pageRequest, synonyms);

        long totalHits = bookPage.getTotalElements();
        boolean isLowQuality = (totalHits == 0) || (totalHits < 3);

        // ISBN 검색은 검색어 품질과 관계없으므로 실패어로 기록하지 않는다
        if (bookPage.isEmpty() && IsbnKeyword.parse(keyword).isEmpty()) {

            // 로그 로직
            searchLogger.warn(
                    "event=SEARCH_FAIL keyword={} totalHits={} source=DB",
                    keyword, totalHits
            );

            // 저품질 로직
            lowQualityKeywordDailyService.recordLowQualityKeyword(keyword, null);
        }

        Page<BookSearchResponse> mappedPage = bookPage.map(book -> BookSearchResponse.builder()
                .id(book.getId())
                .title(book.getTitle())
                .author(book.getAuthor())
                .publisher(book.getPublisher())
                .thumbnailUrl(book.getThumbnailUrl())
                .price(book.getPrice())
                .description(book.getDescription())
                .categoryDepth2(book.getCategory().getCategoryDepth2())
                .isbn(book.getStandardId())
                .publishedDate(book.getPublishedDate() != null ? book.getPublishedDate().toString() : null)
                .mallType(book.getCategory().getMallType())
                .productType(book.getProductType() != null ? book.getProductType().name() : null)
                .build());

        // 최종적으로 바구니(BookSearchListResponse)에 담아서 반환
        // totalCount가 0이면 프론트가 결과 없음 화면을 띄우므로 실제 전체 건수를 넣는다
        // DB 검색은 오타 교정 기능이 없으므로 correctedKeyword는 null을 전달
        return new BookSearchListResponse(mappedPage, totalHits, keyword, null, null);
    }

    @Override
    public List<SuggestionResponse> getSuggestions(String keyword) {
        String cleanKeyword = keyword.trim().toLowerCase();
        if (cleanKeyword.isEmpty()) return List.of();

        List<SuggestionRanker.Candidate> candidates = bookRepository
                .findSuggestionCandidates(cleanKeyword, SuggestionRanker.CANDIDATE_SIZE).stream()
                .map(book -> new SuggestionRanker.Candidate(book.getTitle(), book.getAuthor()))
                .toList();

        return SuggestionRanker.rank(cleanKeyword, candidates);
    }


}
