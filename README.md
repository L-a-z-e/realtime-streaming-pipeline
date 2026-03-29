# Realtime Streaming Pipeline

대용량 영상 업로드부터 HLS 적응형 스트리밍까지 전체 파이프라인을 구현한 프로젝트.

## Architecture

```
┌─────────┐     ┌──────────┐     ┌───────────────────┐     ┌─────────┐
│ Client  │────→│ API      │────→│ LocalStack        │────→│ CDN     │
│ (Upload)│     │ Server   │     │  S3 (Origin)      │     │ (Nginx) │
└─────────┘     └────┬─────┘     │  SQS (Job Queue)  │     └────┬────┘
                     │           └────────┬──────────┘          │
                     ▼                    ▼                     ▼
               SQS 작업 발행     Transcoding Worker      ┌──────────┐
                                  (FFmpeg)               │ HLS.js   │
                                                         │ Player   │
                                                         └──────────┘
```

## 핵심 기능

### 1. Presigned URL Multipart Upload
- 서버가 파일 바이너리를 만지지 않는 무상태 업로드
- S3 Multipart Upload으로 대용량 파일 분할 업로드 + 파트별 재시도
- Resilience4j Bulkhead로 동시 업로드 수 제한

### 2. 비동기 트랜스코딩 파이프라인
- SQS 기반 작업 큐로 트랜스코딩 오프로드
- FFmpeg로 4개 해상도 (1080p/720p/480p/360p) HLS 세그먼팅
- 6초 단위 .ts 세그먼트 + .m3u8 manifest 생성

### 3. HLS 적응형 스트리밍
- 마스터 manifest로 ABR (Adaptive Bitrate) 지원
- HLS.js 기반 웹 플레이어
- Nginx CDN 캐싱 (.ts 7일, .m3u8 5초)

### 4. 장애 대응
- SQS Visibility Timeout 기반 자동 재시도
- 3회 실패 시 DLQ (Dead-Letter Queue) 이동
- Partial Completion: 일부 해상도 실패 시 성공분만 서비스
- 멱등성 체크: 중복 메시지 수신 시 스킵

### 5. 모니터링
- Spring Actuator + Micrometer (커스텀 메트릭)
- Prometheus scrape + Grafana 대시보드

## Tech Stack

| 항목 | 버전 |
|------|------|
| Java | 17 |
| Spring Boot | 3.5.12 |
| AWS SDK v2 | 2.31.3 (S3, SQS) |
| LocalStack | latest |
| PostgreSQL | 18 |
| FFmpeg | 8.1 |
| Nginx | latest |
| Resilience4j | 2.4.0 |
| Testcontainers | BOM |
| Prometheus | v3.3.1 |
| Grafana | 12.0.1 |

## 실행 방법

```bash
# 인프라 실행
docker compose up -d

# 앱 실행
./gradlew bootRun

# 플레이어 접속 (트랜스코딩 완료 후)
open http://localhost:8080/api/videos/{id}/player

# 메트릭 확인
open http://localhost:8080/actuator/prometheus
open http://localhost:9090   # Prometheus
open http://localhost:3000   # Grafana (admin/admin)
```

## API

| Method | Path | 설명 |
|--------|------|------|
| POST | `/api/uploads/init` | Multipart Upload 시작 (Presigned URL 발급) |
| POST | `/api/uploads/complete` | Multipart Upload 완료 (파트 합치기 + 트랜스코딩 시작) |
| GET | `/api/videos/{id}/stream/master.m3u8` | 마스터 manifest |
| GET | `/api/videos/{id}/stream/{res}/playlist.m3u8` | Variant manifest |
| GET | `/api/videos/{id}/stream/{res}/{segment}` | 세그먼트 바이너리 |
| GET | `/api/videos/{id}/player` | HLS.js 웹 플레이어 |

## 테스트

```bash
./gradlew test
```

| 테스트 클래스 | 테스트 수 | 내용 |
|-------------|---------|------|
| UploadIntegrationTest | 3 | Multipart init/complete/파트 수 계산 |
| TranscodeQueueIntegrationTest | 3 | SQS 발행/수신/DLQ/큐 깊이 |
| TranscodeIntegrationTest | 1 | 전체 트랜스코딩 파이프라인 |
| StreamIntegrationTest | 4 | manifest, 세그먼트, 플레이어 |
| TranscodeWorkerTest | 2 | Worker 성공/DLQ 시나리오 |
| BenchmarkTest | 2 | 업로드/트랜스코딩 성능 |

## Benchmark

| 항목 | 결과 |
|------|------|
| 20MB Multipart Upload | 274ms |
| 5초 테스트 영상 트랜스코딩 (4해상도) | 1,627ms |
| 370MB 실제 영상 (43분) | 4해상도 × 436 세그먼트 = 1,744 파일, ~20분 |
