package com.boogle.boogle.search.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JamoUtilTest {

    @Test
    @DisplayName("한글 음절은 초성·중성·종성으로 풀고, 받침이 없으면 둘로 푼다")
    void decompose_hangul() {
        assertThat(JamoUtil.decompose("여행")).isEqualTo("ㅇㅕㅎㅐㅇ");
        assertThat(JamoUtil.decompose("닭")).isEqualTo("ㄷㅏㄺ");
        assertThat(JamoUtil.decompose("자바")).isEqualTo("ㅈㅏㅂㅏ");
    }

    @Test
    @DisplayName("한글이 아닌 글자는 소문자로 그대로 둔다")
    void decompose_other_characters() {
        assertThat(JamoUtil.decompose("Java2 ㅎㄹ")).isEqualTo("java2 ㅎㄹ");
    }

    @Test
    @DisplayName("자모 차이는 넣고, 빼고, 바꾸는 횟수의 최솟값이다")
    void distance() {
        assertThat(JamoUtil.distance(JamoUtil.decompose("여헹"), JamoUtil.decompose("여행"))).isEqualTo(1);
        assertThat(JamoUtil.distance(JamoUtil.decompose("데이타베이스"), JamoUtil.decompose("데이터베이스"))).isEqualTo(1);
        assertThat(JamoUtil.distance("abc", "")).isEqualTo(3);
        assertThat(JamoUtil.distance("kitten", "sitting")).isEqualTo(3);
        assertThat(JamoUtil.distance("같음", "같음")).isZero();
    }
}
