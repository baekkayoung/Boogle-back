package com.boogle.boogle.search.domain;

import java.util.Locale;

// 한글 자모 풀기와 자모 단위 글자 차이
// - 오타는 한 글자 전체보다 자모 하나가 틀린 경우가 많아(여헹 → 여행) 자모로 풀어 비교한다
// - decompose 결과는 db/search/05-typo-words.sql의 search_jamo 함수와 같아야 한다
public final class JamoUtil {

    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String JONG = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    private static final int HANGUL_BASE = 0xAC00;
    private static final int HANGUL_COUNT = 11172;

    private JamoUtil() {
    }

    // 한글 음절은 초성·중성·종성으로 풀고(받침이 없으면 둘), 나머지 글자는 소문자로 그대로 둔다
    // 예) "여행" → "ㅇㅕㅎㅐㅇ", "닭" → "ㄷㅏㄺ", "Java" → "java"
    public static String decompose(String text) {
        StringBuilder result = new StringBuilder();
        text.toLowerCase(Locale.ROOT).codePoints().forEach(c -> {
            int index = c - HANGUL_BASE;
            if (index < 0 || index >= HANGUL_COUNT) {
                result.appendCodePoint(c);
                return;
            }
            result.append(CHO.charAt(index / 588)).append(JUNG.charAt(index % 588 / 28));
            if (index % 28 != 0) {
                result.append(JONG.charAt(index % 28));
            }
        });
        return result.toString();
    }

    // 한 글자를 넣고, 빼고, 바꾸는 횟수의 최솟값 (편집 거리)
    public static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int replace = previous[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                current[j] = Math.min(replace, Math.min(previous[j] + 1, current[j - 1] + 1));
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }
}
