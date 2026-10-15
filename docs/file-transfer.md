# 공통 파일 전송·엑셀 CSV 모듈 (File Transfer & Excel CSV)

## 1. 개요 및 설계 원칙

- **공통화 목적**: 첨부파일 다운로드 HTTP 헤더, 업로드 스트림 바운딩 읽기, 브라우저 다운로드 헬퍼, 엑셀 호환 CSV 추출 규약을 공통 모듈로 중앙화한다.
- **외부 무거운 의존성 배제 (No POI / No xlsx)**: Apache POI, JExcel, 복잡한 xlsx 바이너리 파서나 번들러 의존성을 일체 추가하지 않는다. 엑셀 호환 데이터 내보내기는 UTF-8 BOM(`0xEF, 0xBB, 0xBF`)이 포함된 RFC 4180 준수 CSV 형식을 사용한다.
- **후속 재사용 포인터**:
  - `ICARE-40`: 관리자 바우처 청구 상세·증빙 다운로드·엑셀 발췌
  - `ICARE-45`: 운영 통계 화면·지역/유형/시간대 수요·엑셀 발췌

---

## 2. 서버 측 공통 모듈 계약

### 2.1 FileTransferResponses (`kr.gcare.support.FileTransferResponses`)
- **첨부 헤더 전송 (`attachment`)**:
  - `Content-Disposition`: RFC 5987 / RFC 6266 호환 이중 파일명 헤더 구성 (`filename="asciiFallback.ext"; filename*=UTF-8''encoded.ext`).
  - `Cache-Control: no-store` 및 `Content-Type`, `Content-Length`를 명시적으로 설정.
  - 텍스트 MIME 형식인 경우 `charset=UTF-8` 자동 보정.
- **엑셀 호환 CSV 전송 (`excelCsv`)**:
  - 헤더 목록(`List<String>`) 및 데이터 행 목록(`List<? extends List<String>>`)을 수신.
  - **UTF-8 BOM (`0xEF, 0xBB, 0xBF`)**을 스트림 맨 앞에 주입하여 Microsoft Excel에서 한글 깨짐 없이 정상 인식되도록 처리.
  - 셀 이스케이프: `csvCell`을 통해 셀 내부 쌍따옴표(`"`)를 `""`로 치환하고 전체 셀을 쌍따옴표로 감쌈.
  - 줄바꿈: `\r\n` (CRLF) 표준 준수.
  - 파일 확장자가 누락된 경우 `.csv` 자동 부여.
- **엑셀 호환 CSV 파싱 (`parseExcelCsv`)**:
  - UTF-8 바이트에서 선두 BOM을 제거하고 RFC 4180 스타일 따옴표/쉼표/개행을 파싱한다.
  - `skipHeader=true`이면 첫 비어 있지 않은 행을 헤더로 건너뛴다. 지원 대상자 명단 업로드(`ICARE-36`)가 재사용한다.

### 2.2 BoundedMultipart (`kr.gcare.support.BoundedMultipart`)
- **스트림 바운딩 읽기 (`read(MultipartFile, maxBytes)`)**:
  - 클라이언트가 보낸 파일 크기 헤더만 신뢰하지 않고, 실제 `InputStream`에서 8KB 단위 버퍼로 읽으며 상한(`maxBytes`) 초과 여부를 실시간 검사.
  - 허용 용량 초과 시 `BoundedMultipart.TooLarge` 런타임 예외 발생 (서비스 계층에서 413 등으로 매핑).
  - 스트림 읽기 IO 오류 시 `BoundedMultipart.Unavailable` 예외 발생 (503 매핑).
  - 임시 메모리 소거: 8KB 버퍼는 사용 후 `Arrays.fill(buffer, (byte) 0)`로 즉시 소거.
- **연계**: `CredentialService` 등 업로드 처리 서비스에서 중복 스트림 읽기 코드를 대체하고 공통 적용됨.

---

## 3. 프런트엔드 모듈 계약 (`file-transfer.js`)

- **ES 모듈 원본 제공 (번들러/npm 빌드 없음)**:
  - `parseContentDisposition(header)`: 서버 응답의 `Content-Disposition` 헤더에서 `filename*=UTF-8''` 또는 `filename="..."`을 파싱하여 다운로드 파일명 추출.
  - `fileSelectedLabel(file)`: 파일 객체에서 파일명과 한국어 로케일 바이트 단위 크기 라벨 반환 (`파일명 · 1,234bytes`).
  - `appendFileField(file, fieldName, body)`: `FormData`에 지정된 필드명으로 파일 객체 첨부.
  - `downloadBlob(doc, view, blob, filename)`: `URL.createObjectURL`과 임시 `<a>` 태그 클릭으로 브라우저 다운로드 트리거 후 `revokeObjectURL`로 메모리 해제.
  - `downloadResponse(doc, view, response, fallbackName)`: Fetch `Response`로부터 파일명 파싱, Blob 추출 및 다운로드를 일괄 처리.

---

## 4. 검증 및 후속 적용

- 단위/통합 테스트:
  - `BoundedMultipartTest`: 바운드 이내 정상 읽기, 바운드 초과 시 TooLarge 예외 검증 완료.
  - `FileTransferResponsesTest`: Content-Disposition ASCII/UTF-8 인코딩, BOM 바이트 주입, CSV 셀 이스케이프, 헤더 검증 완료.
  - `tools/file-transfer.test.mjs`: Content-Disposition 파싱, 파일 라벨 포맷팅, FormData 첨부, Blob 다운로드 트리거 Node 환경 검증 완료.
- 증빙 파일 다운로드(`ICARE-50`)는 `FileTransferResponses.attachment`로 `no-store`·RFC 5987 파일명 헤더를 적용한다. 계약은 [증빙 문서](credentials.md#clean-증빙-파일-다운로드--icare-50)를 따른다.
- 이미지 업로드의 표시용 리사이즈·섬네일 생성은 공통 `ImageDerivativeService`가 맡는다(`ICARE-59`, [증빙 문서](credentials.md#이미지-표시용-리사이즈본섬네일--icare-59)). 업무 메모 첨부는 같은 서비스를 재사용한다(`owner_kind=WORK_NOTE_ATTACHMENT`, 체크포인트 3 구현됨. 업로드 검증은 `CredentialFileValidation`, 읽기는 `BoundedMultipart`, 내려받기는 `FileTransferResponses.attachment`를 그대로 쓴다. 상세: [업무 기록](work-notes.md#체크포인트-3--첨부-파일-icare-58)).
- 바우처 청구 엑셀 발췌(`ICARE-40`) 및 운영 통계 엑셀 발췌(`ICARE-45`) 구현 시 위 `FileTransferResponses.excelCsv` 및 `file-transfer.js`를 재사용한다.
