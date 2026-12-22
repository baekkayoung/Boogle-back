package com.boogle.boogle.book.application;

import com.boogle.boogle.book.api.dto.SuggestionResponse;

import java.util.List;

// 자동완성 후보를 화면에 보여 줄 목록으로 정리한다 (Elasticsearch, DB 검색이 같이 쓴다)
// - 제목에는 검색어가 없고 저자에만 있으면 AUTHOR, 아니면 TITLE
// - 같은 (제목, 저자, 종류)는 하나만 남긴다
// - 제목이 검색어와 똑같은 책 → 제목에서 찾은 책 → 저자에서 찾은 책 순서 (같으면 후보 순서 유지)
// - 최대 10개
public final class SuggestionRanker {

    // 검색 엔진에서 가져올 후보 수
    public static final int CANDIDATE_SIZE = 30;

    // 화면에 보여 줄 최대 개수
    public static final int MAX_SUGGESTIONS = 10;

    private SuggestionRanker() {
    }

    public record Candidate(String title, String author) {
    }

    // cleanKeyword: 앞뒤 공백을 지우고 소문자로 바꾼 검색어
    public static List<SuggestionResponse> rank(String cleanKeyword, List<Candidate> candidates) {
        return candidates.stream()
                .map(candidate -> {
                    String title = candidate.title();
                    String author = candidate.author() != null ? candidate.author() : "저자 미상";

                    // 기본은 TITLE 타입으로 설정
                    String type = "TITLE";

                    // 만약 제목에는 키워드가 없고, 저자 이름에만 키워드가 있다면 AUTHOR로 표시
                    if (!title.toLowerCase().contains(cleanKeyword) &&
                            author.toLowerCase().contains(cleanKeyword)) {
                        type = "AUTHOR";
                    }

                    return new SuggestionResponse(title, author, type);
                })
                .distinct() // 혹시 모를 중복 제거
                .sorted((s1, s2) -> {
                    boolean s1Exact = s1.title().equalsIgnoreCase(cleanKeyword);
                    boolean s2Exact = s2.title().equalsIgnoreCase(cleanKeyword);

                    if (s1Exact && !s2Exact) return -1;
                    if (!s1Exact && s2Exact) return 1;

                    return Integer.compare(typePriority(s1.type()), typePriority(s2.type()));
                })
                .limit(MAX_SUGGESTIONS)
                .toList();
    }

    private static int typePriority(String type) {
        return "TITLE".equals(type) ? 1 : 2;
    }
}
