# Benchmark Results

## 환경
- MacOS Darwin 23.3.0, Apple Silicon
- Java 17, Spring Boot 3.5.12
- LocalStack (S3 + SQS), Testcontainers
- FFmpeg 8.1

## 업로드 성능

| 파일 크기 | 방식 | 파트 크기 | 파트 수 | 소요 시간 |
|-----------|------|----------|---------|----------|
| 20MB | Multipart Presigned URL | 5MB | 4 | **274ms** |

- 서버 메모리 사용: 0 (Presigned URL → 서버 바이패스)
- 서버 역할: URL 발급만 (~수 ms)

## 트랜스코딩 성능

### 테스트 영상 (자동 생성)
| 원본 | 해상도 수 | 세그먼트 길이 | 총 소요 시간 |
|------|----------|-------------|-------------|
| 5초 360p 테스트 영상 | 4 (1080p/720p/480p/360p) | 6초 | **1,627ms** |

### 실제 영상 (370MB, 43분 39초, 1080p MKV)
| 해상도 | 세그먼트 수 | 소요 시간 (추정) |
|--------|-----------|----------------|
| 1080p (1920x1080, 5Mbps) | 436 | ~10분 |
| 720p (1280x720, 2.5Mbps) | 436 | ~5분 |
| 480p (854x480, 1Mbps) | 436 | ~3분 |
| 360p (640x360, 500kbps) | 436 | ~2분 |
| **전체** | **1,744 세그먼트** | **~20분** |

- FFmpeg 8.1, libx264, Apple Silicon (M-series)
- 해상도별 순차 처리 (병렬화 미적용)
- S3 다운로드: ~20초 (370MB, LocalStack 로컬)
- 총 생성 파일: 1,744 .ts 세그먼트 + 4 variant playlist + 1 master manifest = **1,749 파일**

## HLS 스트리밍

| 항목 | 결과 |
|------|------|
| Manifest 생성 | master.m3u8 + 4개 variant playlist |
| 세그먼트 포맷 | .ts (6초) |
| ABR 지원 | HLS.js로 대역폭 기반 자동 전환 |
| 캐시 설정 | .ts: 7일, .m3u8: 5초 |

## 장애 대응

| 시나리오 | 결과 |
|---------|------|
| Worker 실패 → 재시도 | SQS visibility timeout 후 메시지 재노출 |
| 3회 실패 → DLQ | 메시지 DLQ 이동, job status = DLQ |
| Partial Completion | 일부 해상도 실패 시 성공분만 서비스 |
| Bulkhead | maxConcurrent=10 초과 시 429 반환 |
| 중복 메시지 (멱등성) | COMPLETED/PROCESSING 상태이면 메시지 삭제 후 스킵 |

### 실행 중 발견된 문제
| 문제 | 원인 | 해결 |
|------|------|------|
| PostgreSQL 18 컨테이너 Exited(1) | 데이터 디렉토리 구조 변경 (`/var/lib/postgresql/data` → `/var/lib/postgresql`) | docker-compose 볼륨 마운트 경로 수정 |
| SQS QueueDoesNotExist | LocalStack init 스크립트가 기본 region(us-east-1)으로 큐 생성, 앱은 ap-northeast-2 | init 스크립트에 `--region ap-northeast-2` 추가 |
| Hibernate 시작 시 멈춤 | `ddl-auto: validate`인데 schema.sql 실행 전에 검증 시도 | `ddl-auto: none` + `defer-datasource-initialization: true` |
| 중복 트랜스코딩 실행 | SQS에 같은 videoId 메시지 2개 → Worker가 둘 다 처리 | Worker에 멱등성 체크 추가 (video status로 스킵) |
| 테스트에서 Worker가 메시지 선 소비 | `@EnableScheduling`이 테스트 중에도 활성화 | `SchedulingConfig` 분리 + `@ConditionalOnProperty`로 테스트 비활성화 |

## 테스트 커버리지

| 테스트 클래스 | 테스트 수 | 내용 |
|-------------|---------|------|
| UploadIntegrationTest | 3 | Multipart init/complete/파트 수 계산 |
| TranscodeQueueIntegrationTest | 3 | SQS 발행/수신/DLQ/큐 깊이 |
| TranscodeIntegrationTest | 1 | 전체 트랜스코딩 파이프라인 |
| StreamIntegrationTest | 4 | master/variant manifest, 세그먼트, 플레이어 |
| TranscodeWorkerTest | 2 | Worker 성공/DLQ 시나리오 |
| BenchmarkTest | 2 | 업로드/트랜스코딩 성능 |
| **총** | **16** | |
