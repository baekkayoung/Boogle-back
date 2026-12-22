package com.boogle.boogle.search.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * DB 검색용 동의어 사전: 검색어 단어 하나를 같이 찾을 단어들로 넓힌다.
 * - Elasticsearch synonym_graph 필터와 같은 뜻으로 넓힌다
 *   "a, b, c" → a·b·c 중 무엇이든 a·b·c 모두
 *   "a, b => c" → a·b는 c로 바꿈(원래 단어는 찾지 않음), c는 그대로
 * - 다른 점: ES는 분석기가 나눈 형태소마다 적용하고, 여기서는 띄어쓰기로 나눈 단어 전체가 규칙의 단어와 같을 때만 적용한다
 *   그래서 "해리 포터" 처럼 띄어쓰기가 있는 단어를 왼쪽(찾는 쪽)에 둔 규칙은 DB 검색에서 쓰이지 않는다
 * - 대소문자는 구분하지 않고, 넓힌 단어는 소문자로 돌려준다
 */
public final class SynonymDictionary {

    private static final SynonymDictionary EMPTY = new SynonymDictionary(Map.of());

    private final Map<String, Set<String>> expansions;

    private SynonymDictionary(Map<String, Set<String>> expansions) {
        this.expansions = expansions;
    }

    public static SynonymDictionary empty() {
        return EMPTY;
    }

    public static SynonymDictionary of(Collection<String> rules) {
        Map<String, Set<String>> expansions = new HashMap<>();
        for (String rule : rules) {
            String[] sides = rule.split("=>", -1);
            if (sides.length == 1) {
                List<String> group = lower(SynonymRuleFormat.terms(sides[0]));
                for (String term : group) add(expansions, term, group);
            } else if (sides.length == 2) {
                List<String> targets = lower(SynonymRuleFormat.terms(sides[1]));
                for (String term : lower(SynonymRuleFormat.terms(sides[0]))) add(expansions, term, targets);
            }
        }
        return new SynonymDictionary(expansions);
    }

    // 규칙이 없는 단어는 그 단어만 돌려준다
    public List<String> expand(String word) {
        String key = word.toLowerCase(Locale.ROOT);
        Set<String> words = expansions.get(key);
        return words == null ? List.of(key) : List.copyOf(words);
    }

    private static void add(Map<String, Set<String>> expansions, String term, List<String> words) {
        expansions.computeIfAbsent(term, k -> new LinkedHashSet<>()).addAll(words);
    }

    private static List<String> lower(List<String> terms) {
        List<String> result = new ArrayList<>();
        for (String term : terms) result.add(term.toLowerCase(Locale.ROOT));
        return result;
    }
}
