package com.boogle.boogle.book.application;

import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.SuggestMode;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;
import co.elastic.clients.elasticsearch.core.search.FieldSuggester;
import co.elastic.clients.elasticsearch.core.search.StringDistance;
import co.elastic.clients.elasticsearch.core.search.SuggestSort;
import co.elastic.clients.elasticsearch.core.search.Suggester;
import co.elastic.clients.json.JsonData;
import com.boogle.boogle.book.api.dto.*;
import com.boogle.boogle.book.domain.IsbnKeyword;
import com.boogle.boogle.book.domain.document.BookDocument;
import com.boogle.boogle.search.application.LowQualityKeywordDailyService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.HighlightQuery;
import org.springframework.data.elasticsearch.core.query.highlight.Highlight;
import org.springframework.data.elasticsearch.core.query.highlight.HighlightField;
import org.springframework.data.elasticsearch.core.query.highlight.HighlightFieldParameters;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(SearchBoostProperties.class)
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "true")
@Slf4j
public class BookSearchEsImpl implements BookSearchService {

    private final ElasticsearchOperations elasticsearchOperations;

    private final LowQualityKeywordDailyService lowQualityKeywordDailyService;

    // 필드별 가중치 (application.yaml search.boost)
    private final SearchBoostProperties boost;

    // 로거
    private static final Logger searchLogger = LoggerFactory.getLogger("SEARCH_FAILURE");
    private static final Logger accessLogger = LoggerFactory.getLogger("ACCESS_LOG");
    private static final Logger errorLogger = LoggerFactory.getLogger("ERROR_LOG");

    @Override
    public BookSearchListResponse search(BookSearchRequest request) {
        // log - 검색 시간 측정
        long startTime = System.currentTimeMillis();

        // 페이징
        Pageable pageable = PageRequest.of(request.page(), request.size());

        try{
        // 정렬 로직 추가
        org.springframework.data.domain.Sort sort;
        String sortParam = request.sort() != null ? request.sort() : "accuracy";

        switch (sortParam) {
            case "title":
                // 상품명순 (한글/영문 오름차순)
                sort = org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.ASC, "title.keyword");
                break;
            case "price_asc":
                // 저가격순
                sort = org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.ASC, "price");
                break;
            case "latest":
                // 신상품순 (출간일 내림차순)
                sort = org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "publishedDate");
                break;
            case "accuracy":
            default:
                // 정확도순 (ES 기본 스코어 정렬)
                sort = org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "_score");
                break;
        }

        // 검색어가 ISBN이면 ISBN으로만 찾는다 (하이픈·10자리 ISBN은 13자리로 바꿈)
        String isbn = IsbnKeyword.parse(request.keyword()).orElse(null);

        NativeQuery query = NativeQuery.builder()
                .withQuery(q -> q.bool(b -> {

                    String keyword = request.keyword().trim();


                    if (isbn != null) {
                        // ISBN 검색: ISBN만 보고 찾는다 (제목·저자 체크박스는 무시하고, 아래 필터는 그대로 적용)
                        b.must(m -> m.term(t -> t.field("isbn").value(isbn)));
                    } else {

                        // ️검색 대상 필드 활성화 결정
                        boolean searchTitle = false;
                        boolean searchAuthor = false;
                        boolean searchPublisher = false;
                        if (request.searchConditions() != null && !request.searchConditions().isEmpty()) {
                            searchTitle = request.searchConditions().contains("title");
                            searchAuthor = request.searchConditions().contains("author");
                            searchPublisher = request.searchConditions().contains("publisher");
                        } else {
                            // 아무것도 선택 안하면 전체 검색
                            searchTitle = true;
                            searchAuthor = true;
                            searchPublisher = true;
                        }

                        // ******** 제목 ******** //
                        // 제목 점수는 본제목(mainTitle)에 준다. 상품명은 "본제목 - 부제" 모양이라,
                        // 부제에 다른 책 이름이 들어간 책("Human Acts - 한강『소년이 온다』영문판")이 원래 책보다 앞서지 않게 한다
                        // 본제목 전체와 검색어가 토씨 하나 안 틀리고 똑같을 때
                        if (searchTitle) {
                            b.should(s -> s.term(t -> t
                                    .field("mainTitle.keyword")
                                    .value(keyword)
                                    .boost(boost.getTitleExact())
                            ));
                        }
                        // 본제목 안에 검색어 문구가 순서대로 그대로 들어있을 때
                        if (searchTitle) {
                            b.should(s -> s.matchPhrase(mp -> mp
                                    .field("mainTitle.raw")
                                    .query(keyword)
                                    .boost(boost.getTitlePhrase()) // 2순위 점수
                            ));
                        }

                        // ******** 작가명 ******** //
                        if (searchAuthor) {
                            // 저자 이름이 하나도 안 틀리고 똑같을 때
                            b.should(s -> s.term(t -> t
                                    .field("author.keyword")
                                    .value(keyword)
                                    .boost(boost.getAuthorExact())
                            ));


                            // 저자 이름이 순서대로 포함될 때
                            b.should(s -> s.matchPhrase(mp -> mp
                                    .field("author.raw")
                                    .query(keyword)
                                    .boost(boost.getAuthorPhrase())
                            ));

                            // 이름의 앞 글자만 쳤을 때
                            b.should(s -> s.match(m -> m
                                    .field("author.authorSuggest")
                                    .query(keyword)
                                    .operator(Operator.And) // 여러 단어 중 하나만 맞는 저자는 제외
                                    .boost(boost.getAuthorPrefix())
                            ));


                        }

                        // ******** 출판사명 ******** //
                        if (searchPublisher) {
                            b.should(s -> s.term(t -> t
                                    .field("publisher.keyword")
                                    .value(keyword)
                                    .boost(boost.getPublisherExact())
                            ));

                            // 출판사 이름에 검색어 단어가 모두 있을 때 ("한빛 미디어" → 한빛미디어)
                            b.should(s -> s.match(m -> m
                                    .field("publisher")
                                    .query(keyword)
                                    .operator(Operator.And)
                                    .boost(boost.getPublisherMatch())
                            ));
                        }


                        // 초성 검색 (autocomplete analyzer 기반)
                        if (searchTitle) {
                            b.should(s -> s.match(m -> m
                                    .field("titleChosung")
                                    .query(keyword)
                                    .operator(Operator.And)
                                    .boost(boost.getTitleChosung())
                            ));
                        }


                        // 일반 매칭 (핵심 필드만!)
                        if (searchTitle) {
                            b.should(s -> s.match(m -> m
                                    .field("mainTitle")
                                    .query(keyword)
                                    .operator(Operator.And)
                                    .boost(boost.getTitleMatch())
                            ));
                            // 부제에만 검색어가 있는 책 ("시나공 정보처리기사 - … C와 자바") 은 낮은 점수로 남긴다
                            b.should(s -> s.match(m -> m
                                    .field("subtitle")
                                    .query(keyword)
                                    .operator(Operator.And)
                                    .boost(boost.getSubtitleMatch())
                            ));
                        }

                        if (searchAuthor) {
                            b.should(s -> s.match(m -> m
                                    .field("author")
                                    .query(keyword)
                                    .operator(Operator.And) // "카", "자바", "나"가 다 있어야 점수 부여
                                    .boost(boost.getAuthorMatch()) // 점수를 낮게 설정해서 제목 매칭을 방해하지 않게 함
                            ));
                        }
                        // 설명 필드
                        // 전체 검색이거나, 특별히 설명 필드를 포함하는 조건일 때만 동작하게
                        if (request.searchConditions() == null || request.searchConditions().isEmpty()) {
                            b.should(s -> s.match(m -> m
                                    .field("description")
                                    .query(keyword)
                                    .boost(boost.getDescriptionMatch())
                                    .minimumShouldMatch("100%") // 단어 누락은 허용하지 않음
                            ));
                        }
                        // 여러 컬럼에 나뉜 검색어 ("한강 소년이 온다" → 한강(저자) + 소년이·온다(제목))
                        // - 각 단어가 검색 대상 필드 중 어디에든 있으면 찾는다 (DB 검색과 같은 규칙)
                        // - 찾는 범위를 넓히는 조건이라 점수는 낮게 두고, 순위는 위의 필드별 조건이 정한다
                        // - cross_fields는 필드들이 같은 분석기를 써야 한다 (네 필드 모두 korean_nori)
                        List<String> crossFields = new ArrayList<>();
                        if (searchTitle) crossFields.add("title");
                        if (searchAuthor) crossFields.add("author");
                        if (searchPublisher) crossFields.add("publisher");
                        if (request.searchConditions() == null || request.searchConditions().isEmpty()) {
                            crossFields.add("description");
                        }
                        if (!crossFields.isEmpty()) {
                            b.should(s -> s.multiMatch(mm -> mm
                                    .query(keyword)
                                    .fields(crossFields)
                                    .type(TextQueryType.CrossFields)
                                    .operator(Operator.And)
                                    .boost(boost.getCrossFields())
                            ));
                        }
                        // 저자 + 본제목으로 찾을 때 ("한강 소년이 온다", "오웰 1984") 그 책을 부제에 이름만 나온 책보다 앞에 둔다
                        if (searchTitle && searchAuthor) {
                            b.should(s -> s.multiMatch(mm -> mm
                                    .query(keyword)
                                    .fields(List.of("mainTitle", "author"))
                                    .type(TextQueryType.CrossFields)
                                    .operator(Operator.And)
                                    .boost(boost.getTitleAuthorMatch())
                            ));
                        }
                        b.minimumShouldMatch("1");
                    }

                   // 가격 필터
                    if (request.priceRange() != null && !request.priceRange().isEmpty()) {
                        String[] prices = request.priceRange().split("-");
                        String min = prices[0];
                        String max = (prices.length > 1 && !prices[1].equals("0"))
                                ? prices[1]
                                : "99999999";

                        b.filter(f -> f.range(r -> r
                                .untyped(u -> u
                                        .field("price")
                                        .gte(JsonData.of(min))
                                        .lte(JsonData.of(max))
                                )
                        ));
                    }

                    // 출간일 필터
                    if (request.dateRange() != null && !request.dateRange().isEmpty()) {
                        b.filter(f -> f.range(r -> r
                                .untyped(u -> u
                                        .field("publishedDate")
                                        .gte(JsonData.of(request.dateRange()))
                                )
                        ));
                    }

                    // 카테고리 필터
                    if (request.categoryDepth2() != null && !request.categoryDepth2().isEmpty()) {
                        b.filter(f -> f.term(t -> t
                                .field("categoryDepth2")
                                .value(request.categoryDepth2())
                        ));
                    }

                    // 국내/국외 필터
                    if (request.productType() != null && !request.productType().isEmpty()) {
                        b.filter(f -> f.term(t -> t
                                .field("productType") // document 정의에 필드명이 대소문자 맞는지 확인
                                .value(request.productType())
                        ));
                    }

                    return b;

                }))
                .withHighlightQuery(new HighlightQuery(
                        new Highlight(List.of(
                                new HighlightField("title"),
                                new HighlightField("description", HighlightFieldParameters.builder()
                                        .withFragmentSize(150)
                                        .withNumberOfFragments(1)
                                        .build())
                        )), BookDocument.class
                ))
                .withPageable(pageable)
                .withSuggester(Suggester.of(s -> s
                        .suggesters("spell-check", FieldSuggester.of(fs -> fs
                                .text(request.keyword().trim()) // 오타 단어
                                .term(t -> t
                                        .field("title.spell")
                                        // 색인에 없는 단어에만 제안한다 (Elasticsearch 기본값)
                                        // Always는 맞게 쓴 단어도 비슷한 다른 단어로 바꿔 "여행" → "여자" 같은 교정어가 저품질 검색어 기록에 남았다
                                        .suggestMode(SuggestMode.Missing)
                                        .sort(SuggestSort.Score)           // 점수 순 정렬
                                        .minWordLength(2)                  // 2글자 이상 단어 포함
                                        .prefixLength(0)                   // 접두사 제한 없음
                                        .maxEdits(2)                       // 오타 2글자까지 허용
                                        .stringDistance(StringDistance.JaroWinkler) // 한글에 안정적
                                )
                        ))
                ))
                .withSort(sort)
                .withAggregation("category_count", Aggregation.of(a -> a
                        .terms(t -> t.field("categoryDepth2").size(20))
                ))
                .build();

        // BookDocument 타입으로 ES에 보내기
        SearchHits<BookDocument> searchHits = elasticsearchOperations.search(query, BookDocument.class);
        // 집계 데이터 추출
        List<AggregationResponse.AggregationBucket> categoryBuckets = new ArrayList<>();
        if (searchHits.hasAggregations()) {
            var aggregations = (ElasticsearchAggregations) searchHits.getAggregations();
            var aggregate = aggregations.aggregationsAsMap().get("category_count").aggregation().getAggregate();

            if (aggregate.isSterms()) {
                categoryBuckets = aggregate.sterms().buckets().array().stream()
                        .map(bucket -> new AggregationResponse.AggregationBucket(
                                bucket.key().stringValue(),
                                bucket.docCount()
                        ))
                        .collect(Collectors.toList());
            }
        }
        // log - 응답 시간 계산 및 느린 검색 경고 로그
        long duration = System.currentTimeMillis() - startTime;
        if(duration > 1000) {
            searchLogger.warn("event=SLOW_SEARCH keyword={} duration={}ms threshold=1000", request.keyword(), duration);
        }


        // 검색 실행해서 오타 교정어 추출하기
        String keyword = request.keyword().trim();
        String esSuggestedKeyword = null;

        if (searchHits.hasSuggest()) {
            var suggestion = searchHits.getSuggest().getSuggestion("spell-check");
            if (suggestion != null && suggestion.getEntries() != null) {
                StringBuilder suggestedSentence = new StringBuilder();
                boolean hasAnyCorrection = false;

                for (var entry : suggestion.getEntries()) {
                    if (!entry.getOptions().isEmpty()) {
                        // 오타 발견: 첫 번째 추천 단어로 교체
                        suggestedSentence.append(entry.getOptions().get(0).getText()).append(" ");
                        hasAnyCorrection = true;
                    } else {
                        // 정상 단어: 원본 유지
                        suggestedSentence.append(entry.getText()).append(" ");
                    }
                }

                if (hasAnyCorrection) {
                    String fullSuggestion = suggestedSentence.toString().trim();
                    if (!keyword.equals(fullSuggestion)) {
                        esSuggestedKeyword = fullSuggestion;
                    }
                }
            }
        }

        // 검색 결과가 3건 미만일 때 실패어 기록하기
        // - ISBN 검색은 결과가 원래 1권이므로 검색어 품질과 관계없어 기록하지 않는다
        if (isbn == null && searchHits.getTotalHits() < 3) {
            searchLogger.warn(
                    "event=SEARCH_FAILURE keyword={} totalHits={} duration={}ms source=ES",
                    keyword, searchHits.getTotalHits(), duration
            );
            // 원본 검색어와 위에서 만든 교정어(있는 경우만)를 DB에 저장됨
            lowQualityKeywordDailyService.recordLowQualityKeyword(keyword, esSuggestedKeyword);
        }

        // 프론트로 보내기 위해 DTO로 매핑하기
        List<BookSearchResponse> bookSearchList = searchHits.getSearchHits().stream()
                .map(hit -> {
                    BookDocument bookdc = hit.getContent();

                    // 하이라이트 텍스트 추출
                    String highlightedTitle = Optional.ofNullable(hit.getHighlightField("title"))
                            .filter( list -> !list.isEmpty())
                            .map(list -> list.get(0))
                            .orElse(bookdc.getTitle()); // 하이라이팅이 없으면 원본 제목 반환

                    String highlightedDesc = Optional.ofNullable(hit.getHighlightField("description"))
                            .filter(list -> !list.isEmpty())
                            .map(list -> list.get(0))
                            .orElse(bookdc.getDescription()); // 하이라이팅이 없으면 원본 설명 반환

                    return BookSearchResponse.builder()
                            .id(Long.parseLong(bookdc.getId()))
                            .title(bookdc.getTitle())
                            .highlightTitle(highlightedTitle)
                            .author(bookdc.getAuthor())
                            .publisher(bookdc.getPublisher())
                            .thumbnailUrl(bookdc.getThumbnailUrl())
                            .price(bookdc.getPrice())
                            .score(toScore(hit.getScore()))
                            .categoryDepth2(bookdc.getCategoryDepth2())
                            .description(bookdc.getDescription())
                            .highlightDescription(highlightedDesc)
                            .isbn(bookdc.getIsbn())
                            .publishedDate(bookdc.getPublishedDate())
                            .mallType(bookdc.getMallType())
                            .productType(bookdc.getProductType())
                            .build();
                }).collect(Collectors.toList());

        // 일치하는 도서가 없을 때만 추천 모드 실행
        // 점수는 검색 필드와 정렬에 따라 달라지므로(정확도순이 아니면 계산되지 않음) 판단 기준으로 쓰지 않음
        long finalTotalHits = searchHits.getTotalHits();

        if (finalTotalHits == 0) {

            // Todo : 교정어가 있으면 재검색 후 반환

            // ip 정보 함께 기록
            String currentIp = getClientIp();
            accessLogger.info("event=SEARCH_RECOMMEND_MODE keyword={} ip={} suggested={} totalHits={}",
                    keyword, currentIp, (esSuggestedKeyword != null ? esSuggestedKeyword:"NONE"), searchHits.getTotalHits());


            // 최근 6개월간 신간 조회
            String sixMonthsAgo = LocalDate.now().minusMonths(6).toString();

            NativeQuery recommendationQuery = NativeQuery.builder()
                    .withQuery(q -> q.range(r -> r
                            .untyped(u -> u
                                    .field("publishedDate")
                                    .gte(JsonData.of(sixMonthsAgo))
                            )
                    ))
                    .withSort(s -> s.field(f -> f.field("publishedDate").order(SortOrder.Desc)))
                    .withPageable(PageRequest.of(0, request.size()))
                    .build();

            SearchHits<BookDocument> recoHits = elasticsearchOperations.search(recommendationQuery, BookDocument.class);

            // 추천 결과 매핑 (score는 0.0)
            bookSearchList = recoHits.getSearchHits().stream()
                    .map(hit -> {
                        BookDocument doc = hit.getContent();
                        return BookSearchResponse.builder()
                                .id(Long.parseLong(doc.getId()))
                                .title(doc.getTitle())
                                .highlightTitle(doc.getTitle())
                                .author(doc.getAuthor())
                                .publisher(doc.getPublisher())
                                .thumbnailUrl(doc.getThumbnailUrl())
                                .price(doc.getPrice())
                                .score(0.0)
                                .categoryDepth2(doc.getCategoryDepth2())
                                .description(doc.getDescription())
                                .highlightDescription(doc.getDescription())
                                .isbn(doc.getIsbn())
                                .publishedDate(doc.getPublishedDate())
                                .mallType(doc.getMallType())
                                .productType(doc.getProductType())
                                .build();
                    }).collect(Collectors.toList());

        }

        // 최종 반환 처리
        Page<BookSearchResponse> pageResult = new PageImpl<>(bookSearchList, pageable, finalTotalHits);

        // BookSearchListResponse 생성 시 계산된 finalTotalHits를 직접 주입
        return new BookSearchListResponse(
                pageResult,
                finalTotalHits,      // 0이면 프론트에서 "결과 없음" 문구와 추천 도서를 보여줌
                keyword,
                esSuggestedKeyword,
                categoryBuckets
        );
    } catch (Exception e) {
        // 전체 에러 로그
            errorLogger.error("event=SEARCH_ERROR keyword={} message={}", request.keyword(), e.getMessage());
            return new BookSearchListResponse(new PageImpl<>(new ArrayList<>(), pageable, 0), 0, request.keyword(), null, new ArrayList<>());
        }
    }



    public List<SuggestionResponse> getSuggestions(String keyword) {
        try {
            String cleanKeyword = keyword.trim().toLowerCase(); // 공백 제거
            if (cleanKeyword.isEmpty()) return List.of(); // 빈 리스트시 반환
            boolean isChosung = cleanKeyword.matches("^[ㄱ-ㅎ]+(\\s+[ㄱ-ㅎ]+)*$"); // 초성 검색 여부 결정 (띄어 써도 초성)
            // 여러 단어인지 ("해리 포터")
            // - phrase_prefix는 단어들이 바로 옆 위치에 있어야 하는데, 자동완성 필드는 앞부분 조각(해, 해리, 포, 포터)마다 위치가 따로 붙어
            //   두 번째 단어를 끝까지 치면 못 찾는다 ("해리 포" 10개 → "해리 포터" 0개)
            // - 그래서 여러 단어면 "단어마다 제목 단어의 앞부분"(match AND) 조건으로도 찾는다. 한 단어는 쿼리를 바꾸지 않는다
            boolean isMultiWord = cleanKeyword.split("\\s+").length > 1;

            NativeQuery query = NativeQuery.builder()
                    .withQuery(q -> q.bool(b -> { // bool 쿼리
                        // 일반 텍스트 검색 (제목, 저자)
                        if (isChosung && isMultiWord) {
                            // 띄어 쓴 초성은 단어마다 제목 초성 단어의 앞부분 ("ㅎㄹ ㅍㅌ")
                            b.must(s -> s.match(m -> m
                                    .field("titleChosung")
                                    .query(cleanKeyword)
                                    .operator(Operator.And)
                                    .boost(boost.getSuggest().getTitleChosung())
                            ));
                        } else if (isChosung) {
                            // 초성이면 초성 필드만 검색
                            b.must(s -> s.matchPhrasePrefix(mpp -> mpp
                                    .field("titleChosung")
                                    .query(cleanKeyword)
                                    .boost(boost.getSuggest().getTitleChosung())
                            ));
                        } else if (isMultiWord) {
                            // 여러 단어: 지금 조건 또는 단어마다 제목 단어의 앞부분
                            b.should(s -> s.multiMatch(mm -> mm
                                    .query(cleanKeyword)
                                    .fields(
                                            withBoost("title.suggest", boost.getSuggest().getTitlePrefix()),
                                            withBoost("author", boost.getSuggest().getAuthorPrefix()))
                                    .type(TextQueryType.PhrasePrefix)
                            ));
                            b.should(s -> s.match(m -> m
                                    .field("title.suggest")
                                    .query(cleanKeyword)
                                    .operator(Operator.And)
                                    .boost(boost.getSuggest().getTitlePrefix())
                            ));
                            b.minimumShouldMatch("1");
                        } else {
                            // 일반 검색은 제목 + 저자만
                            b.must(s -> s.multiMatch(mm -> mm
                                    .query(cleanKeyword)
                                    .fields(
                                            withBoost("title.suggest", boost.getSuggest().getTitlePrefix()),
                                            withBoost("author", boost.getSuggest().getAuthorPrefix()))
                                    .type(TextQueryType.PhrasePrefix)
                            ));
                        }
                        return b;
                    }))

                    .withPageable(PageRequest.of(0, SuggestionRanker.CANDIDATE_SIZE))
                    .build();

            SearchHits<BookDocument> hits = elasticsearchOperations.search(query, BookDocument.class);

            List<SuggestionRanker.Candidate> candidates = hits.getSearchHits().stream()
                    .map(hit -> {
                        BookDocument doc = hit.getContent();
                        String fullTitle = doc.getTitle().replaceAll("&quot;", "\"");
                        return new SuggestionRanker.Candidate(fullTitle, doc.getAuthor());
                    })
                    .toList();

            return SuggestionRanker.rank(cleanKeyword, candidates);

        } catch (Exception e) {
            // 키워드랑 예외 객체 (e)를 함께 넘겨 어디서 터졌는지 확인
            errorLogger.error("event=SUGGEST_ERROR keyword={} message={}", keyword, e.getMessage(), e);
            return List.of();   // 에러 발생 시 빈 리스트 반환
        }
    }

    // 정확도순이 아니면 ES가 점수를 계산하지 않아 NaN이 내려옴
    private Double toScore(float score) {
        return Float.isNaN(score) ? null : (double) score;
    }

    // multi_match 필드 표기 "필드^가중치" (3.0 → "3"처럼 불필요한 소수점은 뺌)
    private String withBoost(String field, float value) {
        return field + "^" + new BigDecimal(Float.toString(value)).stripTrailingZeros().toPlainString();
    }

    // 현재 요청을 보내는 사용자의 IP를 찾아내는 메서드
    private String getClientIp(){
        try{
            HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
            String ip = request.getHeader("x-forwarded-for");
            if(ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)){
                ip = request.getRemoteAddr();
            }
            return ip;
        } catch (Exception e) {
            return "0.0.0.0";
        }
    }

}


