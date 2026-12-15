package com.boogle.boogle.admin.api;

import com.boogle.boogle.admin.api.dto.SynonymRuleRequest;
import com.boogle.boogle.admin.api.dto.SynonymRuleResponse;
import com.boogle.boogle.book.application.SynonymService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;

// 검색 동의어 관리 (관리자 전용, SecurityConfig에서 ADMIN 권한 필요)
@RestController
@RequestMapping("/api/admin/search/synonyms")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "search.es.enabled", havingValue = "true")
public class AdminSynonymController {

    private final SynonymService synonymService;

    // 동의어 규칙 전체 조회 (ES 안에만 있으므로 백업·확인용)
    @GetMapping
    public ResponseEntity<List<SynonymRuleResponse>> findAll() throws IOException {
        return ResponseEntity.ok(synonymService.findAll());
    }

    // 규칙 추가·수정: 저장 즉시 검색에 반영
    @PutMapping("/{ruleId}")
    public ResponseEntity<Void> save(@PathVariable String ruleId, @RequestBody SynonymRuleRequest request) throws IOException {
        synonymService.save(ruleId, request.synonyms());
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/{ruleId}")
    public ResponseEntity<Void> delete(@PathVariable String ruleId) throws IOException {
        synonymService.delete(ruleId);
        return ResponseEntity.noContent().build();
    }
}
