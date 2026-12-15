# DB 검색 SQL

Elasticsearch를 끄고(`search.es.enabled=false`) DB로 검색할 때 필요한 확장·함수·인덱스입니다.
파일 이름 순서대로 실행합니다. 모든 파일은 여러 번 실행해도 안전합니다.

| 파일 | 내용 |
|---|---|
| `00-extensions.sql` | 확장 `pg_bigm`(2글자 조각 인덱스), `fuzzystrmatch`(글자 차이 계산) |
| `01-book-indexes.sql` | 제목·저자·출판사·설명에 2글자 인덱스 (`lower(컬럼)`, 앱 쿼리 모양과 같음) |

## 왜 pg_bigm인가
양방향 LIKE(`'%자바%'`)는 일반 인덱스(B-Tree)를 쓰지 못해 테이블 전체를 읽습니다.
조각 인덱스는 글을 몇 글자씩 잘라 두고 검색어도 같은 크기로 잘라 찾기 때문에, **조각 크기 이상의 검색어**에 인덱스를 씁니다.

| | pg_trgm | pg_bigm |
|---|---|---|
| 자르는 크기 | 3글자 | 2글자 |
| 인덱스를 쓰는 검색어 | 3글자 이상 | 1글자 이상 |
| 설치 | PostgreSQL에 함께 배포 | 별도 확장 (AWS RDS for PostgreSQL은 지원) |

한국어는 "자바", "한강"처럼 2글자 검색어가 많아 pg_bigm을 씁니다.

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

## AWS RDS
pg_bigm은 RDS에 이미 들어 있어 빌드할 필요가 없습니다. `rds_superuser` 권한이 있는 계정으로 같은 SQL 파일을 실행합니다.
파라미터 그룹에서 `rds.allowed_extensions`를 쓰고 있다면 `pg_bigm`, `fuzzystrmatch`가 포함되어 있어야 합니다.
