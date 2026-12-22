package com.boogle.boogle.search.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

// 검색어 오타 교정 (DB 검색 모드)
// - 검색어를 단어로 나눠(글자·숫자가 아닌 것에서 끊음, search_words와 같은 기준) 단어마다 본다
// - 제목 단어 목록에 있는 단어나 한 글자 단어는 그대로 둔다 (맞게 쓴 단어는 바꾸지 않는다)
// - 없는 단어는 자모가 비슷한 후보 중 자모 차이가 가장 작은 단어로, 같으면 책이 많은 단어로 바꾼다
// - 자모 차이가 한도를 넘으면 바꾸지 않는다 (자모 4개 이하는 1, 그보다 길면 2)
// - 바뀐 단어가 하나도 없으면 교정어가 없다
public final class TypoCorrector {

    // 단어 목록에서 가져올 비슷한 후보 수
    public static final int CANDIDATE_SIZE = 20;

    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private TypoCorrector() {
    }

    public record Candidate(String word, String jamo, long bookCount) {
    }

    // 제목 단어 목록
    public interface WordSource {

        boolean contains(String word);

        // 자모가 비슷한 단어를 비슷한 순서로 최대 limit개
        List<Candidate> similar(String jamo, int limit);
    }

    public static Optional<String> correct(String keyword, WordSource words) {
        List<String> result = new ArrayList<>();
        boolean changed = false;
        for (String word : NON_WORD.split(keyword.toLowerCase(Locale.ROOT))) {
            if (word.isEmpty()) continue;
            Optional<String> corrected = (word.length() < 2 || words.contains(word))
                    ? Optional.empty()
                    : closest(word, words);
            result.add(corrected.orElse(word));
            changed |= corrected.isPresent();
        }
        return changed ? Optional.of(String.join(" ", result)) : Optional.empty();
    }

    private static Optional<String> closest(String word, WordSource words) {
        String jamo = JamoUtil.decompose(word);
        int maxDistance = maxDistance(jamo);
        return words.similar(jamo, CANDIDATE_SIZE).stream()
                .map(candidate -> new Scored(candidate, JamoUtil.distance(candidate.jamo(), jamo)))
                .filter(scored -> scored.distance() <= maxDistance)
                .min(Comparator.comparingInt(Scored::distance)
                        .thenComparing(scored -> scored.candidate().bookCount(), Comparator.reverseOrder())
                        .thenComparing(scored -> scored.candidate().word()))
                .map(scored -> scored.candidate().word());
    }

    static int maxDistance(String jamo) {
        return jamo.length() <= 4 ? 1 : 2;
    }

    private record Scored(Candidate candidate, int distance) {
    }
}
