package com.boogle.boogle.book.application;

import com.boogle.boogle.book.api.dto.BookSearchListResponse;
import com.boogle.boogle.book.api.dto.BookSearchRequest;
import com.boogle.boogle.book.domain.document.BookDocument;
import com.boogle.boogle.search.application.LowQualityKeywordDailyService;
import co.elastic.clients.elasticsearch._types.SuggestMode;
import co.elastic.clients.elasticsearch._types.query_dsl.MultiMatchQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.Query;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BookSearchEsImplTest {

    @Mock
    private ElasticsearchOperations elasticsearchOperations;

    @Mock
    private LowQualityKeywordDailyService lowQualityKeywordDailyService;

    private SearchBoostProperties boost;

    private BookSearchEsImpl bookSearchService;

    @BeforeEach
    void setUp() {
        boost = new SearchBoostProperties();
        bookSearchService = new BookSearchEsImpl(elasticsearchOperations, lowQualityKeywordDailyService, boost);
    }

    @Test
    @DisplayName("점수가 낮아도 일치하는 도서가 있으면 검색 결과와 전체 건수를 그대로 반환한다")
    void return_results_when_score_is_low() {
        SearchHits<BookDocument> found = searchHits(17914, 166.0F, hit("민음사 도서", 166.0F));
        stubSearch(found);

        BookSearchListResponse response = bookSearchService.search(request("민음사", "accuracy", 0));

        assertThat(response.totalCount()).isEqualTo(17914);
        assertThat(response.page().getContent()).extracting("title").containsExactly("민음사 도서");
        assertThat(response.page().getContent().get(0).score()).isEqualTo(166.0);
        verifySearchCount(1);
    }

    @Test
    @DisplayName("정확도순이 아니라 점수가 없어도 검색 결과를 반환한다")
    void return_results_when_score_is_not_calculated() {
        SearchHits<BookDocument> found = searchHits(102, Float.NaN, hit("자바 도서", Float.NaN));
        stubSearch(found);

        BookSearchListResponse response = bookSearchService.search(request("자바", "price_asc", 0));

        assertThat(response.totalCount()).isEqualTo(102);
        assertThat(response.page().getContent()).extracting("title").containsExactly("자바 도서");
        assertThat(response.page().getContent().get(0).score()).isNull();
        verifySearchCount(1);
    }

    @Test
    @DisplayName("일치하는 도서가 없으면 전체 건수 0과 함께 신간을 추천한다")
    void recommend_new_books_when_nothing_matches() {
        SearchHits<BookDocument> empty = searchHits(0, Float.NaN);
        SearchHits<BookDocument> newBooks = searchHits(30, Float.NaN, hit("신간", Float.NaN));
        when(elasticsearchOperations.search(any(Query.class), eq(BookDocument.class)))
                .thenReturn(empty, newBooks);

        BookSearchListResponse response = bookSearchService.search(request("없는검색어", "accuracy", 0));

        assertThat(response.totalCount()).isZero();
        assertThat(response.page().getContent()).extracting("title").containsExactly("신간");
        verifySearchCount(2);
    }

    @Test
    @DisplayName("마지막 페이지를 넘어가면 추천 도서 대신 빈 목록과 실제 건수를 반환한다")
    void return_empty_page_when_page_is_out_of_range() {
        SearchHits<BookDocument> outOfRange = searchHits(5, 1192.0F);
        stubSearch(outOfRange);

        BookSearchListResponse response = bookSearchService.search(request("리액트", "accuracy", 10));

        assertThat(response.totalCount()).isEqualTo(5);
        assertThat(response.page().getContent()).isEmpty();
        verifySearchCount(1);
    }

    @Test
    @DisplayName("설정한 가중치가 검색 쿼리에 들어간다")
    void search_query_uses_configured_boost() {
        boost.setTitleExact(7.0F);
        boost.setAuthorMatch(0.5F);
        stubSearch(searchHits(1, 1.0F, hit("자바 도서", 1.0F)));

        bookSearchService.search(request("자바", "accuracy", 0));

        List<co.elastic.clients.elasticsearch._types.query_dsl.Query> should = capturedQuery().bool().should();
        assertThat(should).anySatisfy(q -> {
            assertThat(q.isTerm()).isTrue();
            assertThat(q.term().field()).isEqualTo("mainTitle.keyword");
            assertThat(q.term().boost()).isEqualTo(7.0F);
        });
        assertThat(should).anySatisfy(q -> {
            assertThat(q.isMatch()).isTrue();
            assertThat(q.match().field()).isEqualTo("author");
            assertThat(q.match().boost()).isEqualTo(0.5F);
        });
    }

    @Test
    @DisplayName("조건을 고르지 않으면 단어가 네 필드에 나뉘어 있어도 찾는 조건이 들어간다")
    void search_query_matches_words_across_all_fields() {
        boost.setCrossFields(1.5F);
        stubSearch(searchHits(1, 1.0F, hit("소년이 온다", 1.0F)));

        bookSearchService.search(request("한강 소년이 온다", "accuracy", 0));

        var query = capturedQuery();
        assertThat(crossFieldsQuery(query)).satisfies(mm -> {
            assertThat(mm.fields()).containsExactly("title", "author", "publisher", "description");
            assertThat(mm.operator()).isEqualTo(Operator.And);
        });
        // 가중치는 고정 점수(constant_score)에 준다
        assertThat(query.bool().should()).anySatisfy(q -> {
            assertThat(q.isConstantScore()).isTrue();
            assertThat(q.constantScore().boost()).isEqualTo(1.5F);
        });
    }

    @Test
    @DisplayName("찾는 범위 조건은 맞으면 고정 점수만 주고, 정확도순은 점수가 같으면 최신 책 먼저 보여 준다")
    void cross_fields_scores_constant_and_ties_sorted_by_newest() {
        boost.setCrossFields(1.0F);
        stubSearch(searchHits(1, 1.0F, hit("가공범", 1.0F)));

        bookSearchService.search(request("히가시노 게이고", "accuracy", 0));

        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(elasticsearchOperations).search(captor.capture(), eq(BookDocument.class));
        NativeQuery query = (NativeQuery) captor.getValue();
        var scope = query.getQuery().bool().should().stream()
                .filter(q -> q.isConstantScore())
                .findFirst()
                .orElseThrow(() -> new AssertionError("고정 점수 조건이 없습니다"))
                .constantScore();
        assertThat(scope.boost()).isEqualTo(1.0F);
        assertThat(scope.filter().multiMatch().type()).isEqualTo(TextQueryType.CrossFields);
        assertThat(query.getSort()).containsExactly(
                org.springframework.data.domain.Sort.Order.desc("_score"),
                org.springframework.data.domain.Sort.Order.desc("publishedDate"));
    }

    @Test
    @DisplayName("제목만 고르면 단어 규칙도 제목에서만 찾고 설명은 빠진다")
    void search_query_matches_words_only_in_selected_fields() {
        stubSearch(searchHits(1, 1.0F, hit("소년이 온다", 1.0F)));

        bookSearchService.search(request("소년이 온다", List.of("title")));

        assertThat(crossFieldsQuery(capturedQuery()).fields()).containsExactly("title");
    }

    @Test
    @DisplayName("출판사는 완전 일치가 아니어도 단어가 모두 있으면 찾는다")
    void search_query_matches_publisher_words() {
        boost.setPublisherMatch(9.0F);
        stubSearch(searchHits(1, 1.0F, hit("한빛미디어 도서", 1.0F)));

        bookSearchService.search(request("한빛 미디어", "accuracy", 0));

        assertThat(capturedQuery().bool().should()).anySatisfy(q -> {
            assertThat(q.isMatch()).isTrue();
            assertThat(q.match().field()).isEqualTo("publisher");
            assertThat(q.match().operator()).isEqualTo(Operator.And);
            assertThat(q.match().boost()).isEqualTo(9.0F);
        });
    }

    @Test
    @DisplayName("제목 점수는 본제목에 주고, 부제에만 있는 단어는 낮은 점수로 찾는다")
    void search_query_scores_main_title_and_subtitle() {
        boost.setTitlePhrase(6.0F);
        boost.setTitleMatch(3.0F);
        boost.setSubtitleMatch(0.3F);
        stubSearch(searchHits(1, 1.0F, hit("소년이 온다", 1.0F)));

        bookSearchService.search(request("소년이 온다", List.of("title")));

        List<co.elastic.clients.elasticsearch._types.query_dsl.Query> should = capturedQuery().bool().should();
        assertThat(should).anySatisfy(q -> {
            assertThat(q.isMatchPhrase()).isTrue();
            assertThat(q.matchPhrase().field()).isEqualTo("mainTitle.raw");
            assertThat(q.matchPhrase().boost()).isEqualTo(6.0F);
        });
        assertThat(should).anySatisfy(q -> {
            assertThat(q.isMatch()).isTrue();
            assertThat(q.match().field()).isEqualTo("mainTitle");
            assertThat(q.match().boost()).isEqualTo(3.0F);
        });
        assertThat(should).anySatisfy(q -> {
            assertThat(q.isMatch()).isTrue();
            assertThat(q.match().field()).isEqualTo("subtitle");
            assertThat(q.match().operator()).isEqualTo(Operator.And);
            assertThat(q.match().boost()).isEqualTo(0.3F);
        });
    }

    @Test
    @DisplayName("저자와 제목을 같이 찾으면 단어가 본제목과 저자에 나뉘어 있는 책에 점수를 더 준다")
    void search_query_scores_main_title_with_author() {
        boost.setTitleAuthorMatch(5.0F);
        stubSearch(searchHits(1, 1.0F, hit("소년이 온다", 1.0F)));

        bookSearchService.search(request("한강 소년이 온다", "accuracy", 0));

        assertThat(capturedQuery().bool().should()).anySatisfy(q -> {
            assertThat(q.isMultiMatch()).isTrue();
            assertThat(q.multiMatch().fields()).containsExactly("mainTitle", "author");
            assertThat(q.multiMatch().type()).isEqualTo(TextQueryType.CrossFields);
            assertThat(q.multiMatch().operator()).isEqualTo(Operator.And);
            assertThat(q.multiMatch().boost()).isEqualTo(5.0F);
        });
    }

    @Test
    @DisplayName("제목만 고르면 본제목+저자 조건은 들어가지 않는다")
    void search_query_skips_main_title_with_author_when_author_not_selected() {
        stubSearch(searchHits(1, 1.0F, hit("소년이 온다", 1.0F)));

        bookSearchService.search(request("소년이 온다", List.of("title")));

        assertThat(capturedQuery().bool().should())
                .noneSatisfy(q -> assertThat(q.isMultiMatch() && q.multiMatch().fields().contains("mainTitle")).isTrue());
    }

    @Test
    @DisplayName("검색어가 ISBN이면 ISBN으로만 찾고, 결과가 적어도 실패어로 기록하지 않는다")
    void search_by_isbn() {
        stubSearch(searchHits(1, 1.0F, hit("소년이 온다", 1.0F)));

        bookSearchService.search(request("978-89-364-3412-0", List.of("title")));

        co.elastic.clients.elasticsearch._types.query_dsl.Query query = capturedQuery();
        assertThat(query.bool().must()).singleElement().satisfies(q -> {
            assertThat(q.term().field()).isEqualTo("isbn");
            assertThat(q.term().value().stringValue()).isEqualTo("9788936434120");
        });
        assertThat(query.bool().should()).isEmpty();
        verify(lowQualityKeywordDailyService, never()).recordLowQualityKeyword(any(), any());
    }

    @Test
    @DisplayName("ISBN이 아닌 검색어는 결과가 3건 미만이면 실패어로 기록한다")
    void search_records_low_quality_keyword() {
        stubSearch(searchHits(1, 1.0F, hit("자바 도서", 1.0F)));

        bookSearchService.search(request("자바", "accuracy", 0));

        verify(lowQualityKeywordDailyService).recordLowQualityKeyword(eq("자바"), any());
    }

    @Test
    @DisplayName("설정한 가중치가 자동완성 쿼리에 들어간다")
    void suggestion_query_uses_configured_boost() {
        boost.getSuggest().setTitlePrefix(4.5F);
        boost.getSuggest().setAuthorPrefix(2.0F);
        stubSearch(searchHits(0, Float.NaN));

        bookSearchService.getSuggestions("자바");

        assertThat(capturedQuery().bool().must().get(0).multiMatch().fields())
                .containsExactly("title.suggest^4.5", "author^2");
    }

    @Test
    @DisplayName("자동완성: 여러 단어면 지금 조건에 더해 단어마다 제목 단어의 앞부분 조건(match AND)으로도 찾는다")
    void suggestion_multi_word_adds_title_word_prefix_and() {
        boost.getSuggest().setTitlePrefix(4.5F);
        stubSearch(searchHits(0, Float.NaN));

        bookSearchService.getSuggestions("해리 포터");

        var bool = capturedQuery().bool();
        assertThat(bool.must()).isEmpty();
        assertThat(bool.minimumShouldMatch()).isEqualTo("1");
        assertThat(bool.should()).hasSize(2);
        assertThat(bool.should().get(0).multiMatch().type()).isEqualTo(TextQueryType.PhrasePrefix);
        var match = bool.should().get(1).match();
        assertThat(match.field()).isEqualTo("title.suggest");
        assertThat(match.query().stringValue()).isEqualTo("해리 포터");
        assertThat(match.operator()).isEqualTo(Operator.And);
        assertThat(match.boost()).isEqualTo(4.5F);
    }

    @Test
    @DisplayName("자동완성: 한 단어는 지금 쿼리 그대로다 (phrase_prefix 하나)")
    void suggestion_single_word_keeps_query() {
        stubSearch(searchHits(0, Float.NaN));

        bookSearchService.getSuggestions("해리");

        var bool = capturedQuery().bool();
        assertThat(bool.should()).isEmpty();
        assertThat(bool.must()).hasSize(1);
        assertThat(bool.must().get(0).multiMatch().type()).isEqualTo(TextQueryType.PhrasePrefix);
    }

    @Test
    @DisplayName("자동완성: 띄어 쓴 초성은 초성 필드에서 단어마다 앞부분(match AND)으로 찾고, 붙인 초성은 그대로다")
    void suggestion_spaced_chosung_uses_chosung_and() {
        boost.getSuggest().setTitleChosung(5F);
        stubSearch(searchHits(0, Float.NaN));

        bookSearchService.getSuggestions("ㅎㄹ ㅍㅌ");
        bookSearchService.getSuggestions("ㅎㄹㅍㅌ");

        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(elasticsearchOperations, times(2)).search(captor.capture(), eq(BookDocument.class));
        var spaced = ((NativeQuery) captor.getAllValues().get(0)).getQuery().bool().must().get(0).match();
        assertThat(spaced.field()).isEqualTo("titleChosung");
        assertThat(spaced.operator()).isEqualTo(Operator.And);
        assertThat(spaced.boost()).isEqualTo(5F);
        var joined = ((NativeQuery) captor.getAllValues().get(1)).getQuery().bool().must().get(0);
        assertThat(joined.isMatchPhrasePrefix()).isTrue();
        assertThat(joined.matchPhrasePrefix().field()).isEqualTo("titleChosung");
    }

    @Test
    @DisplayName("오타 교정은 색인에 없는 단어에만, 짧은 단어는 자모 1개·긴 단어(자모 5개 이상)는 2개 틀림까지 제안받는다")
    void spell_check_suggests_only_missing_terms() {
        stubSearch(searchHits(3, 1.0F));

        bookSearchService.search(request("여행", "accuracy", 0));

        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(elasticsearchOperations).search(captor.capture(), eq(BookDocument.class));
        var suggesters = ((NativeQuery) captor.getValue()).getSuggester().suggesters();
        var shortTerm = suggesters.get("spell-check").term();
        assertThat(shortTerm.field()).isEqualTo("title.spell");
        assertThat(shortTerm.suggestMode()).isEqualTo(SuggestMode.Missing);
        assertThat(shortTerm.maxEdits()).isEqualTo(1);
        assertThat(shortTerm.minWordLength()).isEqualTo(2);
        var longTerm = suggesters.get("spell-check-long").term();
        assertThat(longTerm.field()).isEqualTo("title.spell");
        assertThat(longTerm.suggestMode()).isEqualTo(SuggestMode.Missing);
        assertThat(longTerm.maxEdits()).isEqualTo(2);
        assertThat(longTerm.minWordLength()).isEqualTo(5);
    }

    private co.elastic.clients.elasticsearch._types.query_dsl.Query capturedQuery() {
        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(elasticsearchOperations).search(captor.capture(), eq(BookDocument.class));
        return ((NativeQuery) captor.getValue()).getQuery();
    }

    private void stubSearch(SearchHits<BookDocument> hits) {
        when(elasticsearchOperations.search(any(Query.class), eq(BookDocument.class))).thenReturn(hits);
    }

    private void verifySearchCount(int count) {
        verify(elasticsearchOperations, times(count)).search(any(Query.class), eq(BookDocument.class));
    }

    private BookSearchRequest request(String keyword, String sort, int page) {
        return new BookSearchRequest(keyword, null, null, null, null, null, null, page, 15, sort);
    }

    private BookSearchRequest request(String keyword, List<String> searchConditions) {
        return new BookSearchRequest(keyword, null, null, searchConditions, null, null, null, 0, 15, "accuracy");
    }

    // 찾는 범위를 넓히는 cross_fields 조건 (고정 점수 constant_score 안에 있다)
    private MultiMatchQuery crossFieldsQuery(co.elastic.clients.elasticsearch._types.query_dsl.Query query) {
        return query.bool().should().stream()
                .filter(q -> q.isConstantScore())
                .map(q -> q.constantScore().filter())
                .filter(q -> q.isMultiMatch() && q.multiMatch().type() == TextQueryType.CrossFields)
                .map(q -> q.multiMatch())
                .findFirst()
                .orElseThrow(() -> new AssertionError("cross_fields 조건이 없습니다"));
    }

    @SafeVarargs
    @SuppressWarnings("unchecked")
    private SearchHits<BookDocument> searchHits(long total, float maxScore, SearchHit<BookDocument>... hits) {
        SearchHits<BookDocument> searchHits = mock(SearchHits.class);
        lenient().when(searchHits.getTotalHits()).thenReturn(total);
        lenient().when(searchHits.getMaxScore()).thenReturn(maxScore);
        lenient().when(searchHits.getSearchHits()).thenReturn(List.of(hits));
        return searchHits;
    }

    @SuppressWarnings("unchecked")
    private SearchHit<BookDocument> hit(String title, float score) {
        SearchHit<BookDocument> hit = mock(SearchHit.class);
        lenient().when(hit.getContent()).thenReturn(BookDocument.builder().id("1").title(title).build());
        lenient().when(hit.getScore()).thenReturn(score);
        return hit;
    }
}
