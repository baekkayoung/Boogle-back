package com.boogle.boogle.book.application;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * ES 검색 필드별 가중치(boost)
 * - 값은 application.yaml의 search.boost에서 바꾼다. (코드 수정·재빌드 없이 재시작만으로 반영)
 * - 값은 yaml 한 곳에만 둔다. 빠진 항목이 없는지는 SearchBoostPropertiesTest가 확인한다.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "search.boost")
public class SearchBoostProperties {

    // ******** 검색 ******** //
    private float titleExact;        // 제목 전체가 검색어와 똑같을 때
    private float titlePhrase;       // 제목에 검색어 문구가 순서대로 들어 있을 때
    private float titleMatch;        // 제목 형태소에 검색어 단어가 모두 있을 때
    private float titleChosung;      // 제목 초성 앞부분이 일치할 때
    private float subtitleMatch;     // 부제에 검색어 단어가 모두 있을 때
    private float titleAuthorMatch;  // 검색어 단어가 본제목과 저자에 나뉘어 모두 있을 때 ("한강 소년이 온다")

    private float authorExact;       // 저자 이름이 똑같을 때
    private float authorPhrase;      // 저자 이름이 순서대로 포함될 때
    private float authorPrefix;      // 저자 이름 앞부분만 입력했을 때
    private float authorMatch;       // 저자 형태소 일치 (과분절된 외래어 이름이 제목 매칭을 방해하지 않게 낮게)

    private float publisherExact;    // 출판사 이름이 똑같을 때
    private float publisherMatch;    // 출판사 이름에 검색어 단어가 모두 있을 때

    private float descriptionMatch;  // 설명에 검색어 단어가 모두 있을 때

    private float crossFields;       // 검색어 단어가 여러 필드에 나뉘어 모두 있을 때 (찾는 범위용, 낮게)

    // ******** 자동완성 ******** //
    private Suggest suggest = new Suggest();

    @Getter
    @Setter
    public static class Suggest {
        private float titleChosung;  // 초성 입력 시 제목 초성
        private float titlePrefix;   // 제목 앞부분
        private float authorPrefix;  // 저자 앞부분
    }
}
