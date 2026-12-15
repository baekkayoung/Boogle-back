package com.boogle.boogle.admin.api.dto;

// 예) {"synonyms": "react, 리액트, 리엑트"}  (빈 값 검사는 SynonymService에서 400으로 처리)
public record SynonymRuleRequest(String synonyms) {
}
