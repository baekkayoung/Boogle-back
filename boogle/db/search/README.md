# DB 검색 SQL

Elasticsearch를 끄고(`search.es.enabled=false`) DB로 검색할 때 필요한 확장·함수·인덱스·테이블입니다.
파일 이름 순서대로 실행합니다. 모든 파일은 여러 번 실행해도 안전합니다.

| 파일 | 내용 |
|---|---|
| `00-extensions.sql` | 확장 `pg_bigm`(2글자 조각 인덱스), `fuzzystrmatch`(글자 차이 계산) |
| `01-book-indexes.sql` | 띄어쓰기 무시 함수 `search_compact`, 제목·저자·출판사(`search_compact(컬럼)`)와 설명(`lower(description)`)에 2글자 인덱스. 앱 쿼리 모양과 같음 |
| `02-search-synonym.sql` | 검색 동의어 규칙 테이블 `search_synonym` |
| `03-title-chosung.sql` | 제목 초성 함수 `search_chosung`, 제목 초성 2글자 인덱스 |
| `04-suggest-words.sql` | 자동완성용 단어 함수 `search_words`, 제목·저자 단어 2글자 인덱스 |
| `05-typo-words.sql` | 오타 교정용 자모 함수 `search_jamo`, 제목 단어 목록 `search_title_word`(구체화 뷰)와 인덱스 |

## 왜 pg_bigm인가
양방향 LIKE(`'%자바%'`)는 일반 인덱스(B-Tree)를 쓰지 못해 테이블 전체를 읽습니다.
조각 인덱스는 글을 몇 글자씩 잘라 두고 검색어도 같은 크기로 잘라 찾기 때문에, **조각 크기 이상의 검색어**에 인덱스를 씁니다.

| | pg_trgm | pg_bigm |
|---|---|---|
| 자르는 크기 | 3글자 | 2글자 |
| 인덱스를 쓰는 검색어 | 3글자 이상 | 1글자 이상 |
| 설치 | PostgreSQL에 함께 배포 | 별도 확장 (AWS RDS for PostgreSQL은 지원) |

한국어는 "자바", "한강"처럼 2글자 검색어가 많아 pg_bigm을 씁니다.

## 띄어쓰기 무시 (search_compact)
제목·저자·출판사는 `search_compact(컬럼)`(소문자로 바꾸고 공백·특수 빈칸을 지운 값)과 검색어 단어를 비교합니다. 그래서 "해리포터"로 "해리 포터와 마법사의 돌"을, "어린왕자"로 "어린 왕자"를 찾습니다.

- 설명은 글이 길어 서로 다른 단어가 붙어 엉뚱한 책이 많이 걸리므로 `lower(description)` 그대로 비교합니다.
- `search_compact` 내용을 바꾸면 이 함수로 만든 인덱스를 다시 만들어야 합니다(`REINDEX INDEX ...`).

## 검색 동의어 (search_synonym)
동의어 규칙의 형식과 관리자 API(`/api/admin/search/synonyms`)는 ES 모드와 같습니다. 예) `react, 리액트, 리엑트`, `리엑트 => 리액트`

- 테이블이 비어 있으면 앱이 시작할 때 `elasticsearch/synonyms.txt`로 채웁니다. 규칙이 하나라도 있으면 그대로 둡니다.
- DB 검색은 검색할 때마다 규칙을 읽어, 띄어쓰기로 나눈 단어가 규칙의 단어와 같으면 그 규칙의 단어들 중 하나라도 있는 책을 찾습니다.
- ES는 분석기가 나눈 형태소마다 규칙을 적용하므로 결과가 다를 수 있습니다. 예) "자바스크립트"는 ES에서만 "자바" 규칙이 적용됩니다. 띄어쓰기가 있는 단어를 왼쪽(찾는 쪽)에 둔 규칙(`해리 포터 => harry potter`)은 DB 검색에서 쓰이지 않습니다.

## 제목 초성 (search_chosung)
초성으로만 된 검색어 단어("ㅎㄹ ㅍㅌ")는 제목 초성으로도 찾습니다. Elasticsearch `titleChosung` 필드와 같은 규칙입니다.

- `search_chosung(title)`은 제목을 초성 단어로 바꿉니다. 예) "해리 포터와 마법사의 돌" → " ㅎㄹ ㅍㅌㅇ ㅁㅂㅅㅇ ㄷ"
- 앱은 `search_chosung(title) like '% ㅎㄹ%'`로 **제목 어떤 단어의 앞부분**인지 봅니다. 단어 중간("ㅌㅇ")이나 단어를 넘어 이어지는 초성("ㄹㅍ")으로는 찾지 않습니다.
- 띄어 쓴 제목은 붙인 초성으로 찾지 않습니다("ㅎㄹㅍㅌ"로 "해리 포터"를 못 찾음). ES도 같습니다.
- `search_chosung` 내용을 바꾸면 이 함수로 만든 인덱스를 다시 만들어야 합니다(`REINDEX INDEX idx_books_title_chosung_bigm`).

## 자동완성 (search_words)
검색창 자동완성(`/api/search/suggestions`)은 제목·저자 **단어의 앞부분**으로 찾습니다.

- `search_words(t)`는 글을 단어 모양으로 바꿉니다. 예) "Do it! 점프 투 파이썬" → " do it 점프 투 파이썬"
- 제목: 검색어 단어마다 `search_words(title) like '% 단어%'` (순서 무관). "해리 포터" → 해리 포터와 마법사의 돌
- 저자: 이어진 단어의 앞부분 `search_words(author) like '% 히가시노 게%'`
- 초성으로만 된 검색어("ㅎㄹ ㅍㅌ")는 제목 초성으로 찾습니다(`search_chosung`, 띄어 써도 됨)
- 순서: 제목이 검색어와 같음 → 제목이 검색어로 시작 → 제목에서 찾음 → 저자에서 찾음 → 짧은 제목. 30권을 가져와 Elasticsearch와 같은 정리(`SuggestionRanker`)로 10개를 보여 줍니다.

## 오타 교정 (search_title_word)
검색 결과가 3건 미만이면 검색 응답의 `correctedKeyword`와 저품질 검색어 기록에 교정어를 넣습니다.

- `search_title_word`는 제목 단어(2글자 이상)와 그 자모, 그 단어가 제목에 있는 책 수를 담은 구체화 뷰입니다.
- 검색어 단어가 목록에 있으면 그대로 둡니다(맞게 쓴 단어는 바꾸지 않음).
- 없는 단어는 자모로 풀어(여헹 → ㅇㅕㅎㅔㅇ) `jamo =% '자모'`(pg_bigm 유사도)로 후보 20개를 찾고, 앱(`TypoCorrector`)이 자모 차이가 가장 작은 단어를 고릅니다. 같으면 책이 많은 단어를 고르고, 차이가 한도(자모 4개 이하 1, 더 길면 2)를 넘으면 바꾸지 않습니다.
- **책이 바뀌면 목록을 새로 고쳐야 합니다**: `REFRESH MATERIALIZED VIEW CONCURRENTLY search_title_word`. DB 검색 모드 앱은 시작할 때 백그라운드에서 한 번 새로 고칩니다. 알라딘 API 종료로 배치가 새 책을 받지 않아 지금은 이것으로 충분하고, 책이 계속 늘어나게 되면 정기 새로 고침을 추가해야 합니다.
- 만드는 시간(측정): 1만 4천 권 4초, 6만 5천 권 5.6초(새로 고침 8.3초), 33만 권 28.8초(새로 고침 24.3초)
- `search_jamo` 내용을 바꾸면 `JamoUtil.decompose`도 같이 바꾸고 목록을 다시 만들어야 합니다.

## 로컬 (docker compose)
공식 `postgres:16` 이미지에는 pg_bigm이 없어 `Dockerfile-pg`로 빌드합니다.

```bash
cd boogle
docker compose build db
docker compose up -d db
for f in db/search/*.sql; do
  docker exec -i boogle-postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 < "$f"
done
```

- 이미지의 PostgreSQL 버전은 `postgres:16`과 같습니다. 빌드 단계와 실행 단계를 나눠, 빌드용 패키지를 설치할 때 PostgreSQL이 함께 올라가지 않게 했습니다.
- 기존 데이터 볼륨(`pgdata`)은 그대로 씁니다. PostgreSQL 16끼리라 데이터 형식이 같습니다.

## 운영 DB에 인덱스를 만들 때
`CREATE INDEX`는 만드는 동안 `books` 테이블 쓰기를 막습니다. 데이터가 있는 운영 DB에서는 `01-book-indexes.sql`의 각 문장을 `CREATE INDEX CONCURRENTLY IF NOT EXISTS ...`로 바꿔 하나씩 실행합니다(트랜잭션 밖에서만 가능).

예전 `lower(컬럼)` 인덱스가 있는 DB를 바꿀 때는 이 순서로 합니다.
1. `search_compact` 함수를 만든다.
2. 새 인덱스 3개를 `CREATE INDEX CONCURRENTLY`로 만든다.
3. 새 앱을 배포한다. (예전 앱은 `lower(컬럼)`을 쓰므로, 배포 전에 예전 인덱스를 지우면 검색이 느려진다)
4. 예전 인덱스 3개를 `DROP INDEX CONCURRENTLY IF EXISTS`로 지운다.

## AWS RDS
pg_bigm은 RDS에 이미 들어 있어 빌드할 필요가 없습니다. `rds_superuser` 권한이 있는 계정으로 같은 SQL 파일을 실행합니다.
파라미터 그룹에서 `rds.allowed_extensions`를 쓰고 있다면 `pg_bigm`, `fuzzystrmatch`가 포함되어 있어야 합니다.
