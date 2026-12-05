package vn.ptqd.drs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class GeminiFieldParserTest {
    @TempDir Path directory;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test void flagsEvenOneCharMismatchAndNeverReformatsInWordParagraphs() throws Exception {
        Path docFile = directory.resolve("bien-ban.docx");
        try (var doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(docFile)) {
            doc.createParagraph().createRun().setText("BIÊN BẢN RÀ SOÁT HỒ SƠ ĐẤT ĐAI");
            doc.createParagraph().createRun().setText("Ông Trần Văn Bình, thửa 12, tờ bản đồ 05, diện tích 120.5 m2, loại đất ONT");
            doc.createParagraph().createRun().setText("Bà Nguyễn Thị Ánh, thửa 18, tờ bản đồ 07, diện tích 85,5 m2");
            doc.createParagraph().createRun().setText("Hộ ông Lê Văn Cường, đoạn cuối bị mờ @@@");
            doc.write(out);
        }

        GeminiFieldParser parser = new GeminiFieldParser(mapper, true, (sys, prompt, schema) -> """
            {
              "rows": [
                {
                  "rowIndex": 0,
                  "isDataRow": false,
                  "fields": [],
                  "unrecognizedSegments": []
                },
                {
                  "rowIndex": 1,
                  "isDataRow": true,
                  "fields": [
                    {"field": "fullName", "value": "Trần Văn Bình", "sourceSpan": "Ông Trần Văn Bình", "status": "OK"},
                    {"field": "parcelNo", "value": "12", "sourceSpan": "thửa 12", "status": "OK"},
                    {"field": "mapSheet", "value": "05", "sourceSpan": "tờ bản đồ 05", "status": "OK"},
                    {"field": "areaM2", "value": "120.5", "sourceSpan": "diện tích 120.5 m2", "status": "OK"},
                    {"field": "landUse", "value": "ONT", "sourceSpan": "loại đất ONT", "status": "OK"}
                  ],
                  "unrecognizedSegments": []
                },
                {
                  "rowIndex": 2,
                  "isDataRow": true,
                  "fields": [
                    {"field": "fullName", "value": "Nguyễn Thị Anh", "sourceSpan": "Bà Nguyễn Thị Ánh", "status": "OK"},
                    {"field": "parcelNo", "value": "18", "sourceSpan": "thửa 18", "status": "OK"},
                    {"field": "mapSheet", "value": "07", "sourceSpan": "tờ bản đồ 07", "status": "OK"},
                    {"field": "areaM2", "value": "85,5", "sourceSpan": "diện tích 85,5 m2", "status": "INVALID_FORMAT", "reason": "Dùng dấu phẩy"}
                  ],
                  "unrecognizedSegments": []
                },
                {
                  "rowIndex": 3,
                  "isDataRow": true,
                  "fields": [
                    {"field": "fullName", "value": "Lê Văn Cường", "sourceSpan": "Hộ ông Lê Văn Cường", "status": "OK"},
                    {"field": "parcelNo", "value": null, "status": "NOT_FOUND", "reason": "Thiếu số thửa"},
                    {"field": "mapSheet", "value": null, "status": "NOT_FOUND", "reason": "Thiếu tờ bản đồ"},
                    {"field": "areaM2", "value": null, "status": "NOT_FOUND", "reason": "Thiếu diện tích"}
                  ],
                  "unrecognizedSegments": ["đoạn cuối bị mờ @@@"]
                }
              ]
            }
            """);

        OfficeReader reader = new OfficeReader(parser);
        var drafts = reader.read(docFile, "bien-ban.docx");

        assertThat(drafts).hasSize(3);

        assertThat(drafts.get(0).values())
            .containsEntry("fullName", "Trần Văn Bình")
            .containsEntry("parcelNo", "12")
            .containsEntry("mapSheet", "05")
            .containsEntry("areaM2", "120.5")
            .containsEntry("landUse", "ONT");
        assertThat(drafts.get(0).values().getOrDefault("_warnings", "")).isEmpty();

        assertThat(drafts.get(1).values().get("_warnings"))
            .contains("CHAR_MISMATCH")
            .contains("INVALID_FORMAT");
        assertThat(drafts.get(1).values())
            .containsEntry("areaM2", "85,5")
            .containsEntry("fullName", "Bà Nguyễn Thị Ánh");
        assertThat(drafts.get(1).values().get("_issueDetails"))
            .contains("Sai lệch ký tự")
            .contains("85,5");

        assertThat(drafts.get(2).values().get("_warnings"))
            .contains("NOT_FOUND")
            .contains("UNREADABLE");
        assertThat(drafts.get(2).values().get("_issueDetails"))
            .contains("Không nhận dạng được đoạn")
            .contains("Số thửa");
    }

    @Test void flagsInvalidFormatFormulaErrorAndMissingFieldsInExcelWithoutReformatting() throws Exception {
        Path xlsx = directory.resolve("excel-errors.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            var sheet = book.createSheet("DuLieu");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("Họ và tên");
            h.createCell(1).setCellValue("Số thửa");
            h.createCell(2).setCellValue("Tờ bản đồ");
            h.createCell(3).setCellValue("Diện tích dự kiến thu hồi");
            h.createCell(4).setCellValue("Thông tin bổ sung");

            var r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("Phạm Văn A");
            r1.createCell(1).setCellValue("10");
            r1.createCell(3).setCellValue("125a");
            r1.createCell(4).setCellValue("Tờ 02, đất CLN");

            var r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue("Trần Thị B");
            r2.createCell(1).setCellValue("11");
            r2.createCell(2).setCellValue("03");
            r2.createCell(3).setCellErrorValue(FormulaError.VALUE.getCode());
            book.write(out);
        }

        OfficeReader readerNoAi = new OfficeReader(GeminiFieldParser.disabled());
        var rowsNoAi = readerNoAi.read(xlsx, "excel-errors.xlsx");
        assertThat(rowsNoAi).hasSize(2);
        assertThat(rowsNoAi.get(0).values()).containsEntry("areaM2", "125a");
        assertThat(rowsNoAi.get(0).values().get("_warnings"))
            .contains("INVALID_FORMAT")
            .contains("NOT_FOUND");
        assertThat(rowsNoAi.get(1).values().get("_warnings")).contains("UNREADABLE");

        GeminiFieldParser parser = new GeminiFieldParser(mapper, true, (sys, prompt, schema) -> """
            {
              "rows": [
                {
                  "rowIndex": 0,
                  "isDataRow": true,
                  "fields": [
                    {"field": "mapSheet", "value": "02", "sourceSpan": "Tờ 02", "status": "OK"},
                    {"field": "landUse", "value": "CLN", "sourceSpan": "đất CLN", "status": "OK"}
                  ],
                  "unrecognizedSegments": []
                },
                {
                  "rowIndex": 1,
                  "isDataRow": true,
                  "fields": [
                    {"field": "areaM2", "value": "#VALUE!", "sourceSpan": "#VALUE!", "status": "UNREADABLE", "reason": "Lỗi công thức Excel"}
                  ],
                  "unrecognizedSegments": []
                }
              ]
            }
            """);
        OfficeReader readerWithAi = new OfficeReader(parser);
        var rowsWithAi = readerWithAi.read(xlsx, "excel-errors.xlsx");
        assertThat(rowsWithAi.get(0).values())
            .containsEntry("mapSheet", "02")
            .containsEntry("landUse", "CLN")
            .containsEntry("areaM2", "125a");
        assertThat(rowsWithAi.get(0).values().get("_warnings"))
            .contains("INVALID_FORMAT")
            .doesNotContain("NOT_FOUND");
        assertThat(rowsWithAi.get(1).values().get("_warnings")).contains("UNREADABLE");
    }

    @Test void mapsUnknownExcelColumnsViaGeminiWhenHeaderDiffers() throws Exception {
        Path xlsx = directory.resolve("unknown-headers.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            var sheet = book.createSheet("BangKe");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("Tên chủ hộ");
            h.createCell(1).setCellValue("Mã lô đất");
            h.createCell(2).setCellValue("Số hiệu tờ");
            h.createCell(3).setCellValue("Số m2 lấy");

            var r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("Đỗ Văn Nam");
            r1.createCell(1).setCellValue("44");
            r1.createCell(2).setCellValue("09");
            r1.createCell(3).setCellValue(210.5);
            book.write(out);
        }

        GeminiFieldParser parser = new GeminiFieldParser(mapper, true, (sys, prompt, schema) -> {
            if (prompt.contains("\"headers\"")) {
                return """
                    {
                      "mappings": [
                        {"colIndex": 0, "targetField": "fullName", "exactHeaderText": "Tên chủ hộ"},
                        {"colIndex": 1, "targetField": "parcelNo", "exactHeaderText": "Mã lô đất"},
                        {"colIndex": 2, "targetField": "mapSheet", "exactHeaderText": "Số hiệu tờ"},
                        {"colIndex": 3, "targetField": "areaM2", "exactHeaderText": "Số m2 lấy"}
                      ]
                    }
                    """;
            }
            return "{\"rows\": []}";
        });

        OfficeReader reader = new OfficeReader(parser);
        var rows = reader.read(xlsx, "unknown-headers.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values())
            .containsEntry("fullName", "Đỗ Văn Nam")
            .containsEntry("parcelNo", "44")
            .containsEntry("mapSheet", "09")
            .containsEntry("areaM2", "210.5");
    }

    @Test void neverCallsExternalGeminiWhenUserHasNotOptedInOrWhenTimeoutFallsBackCleanly() throws Exception {
        Path xlsx = directory.resolve("opt-in-guard.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            var sheet = book.createSheet("DuLieu");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("Họ và tên");
            h.createCell(1).setCellValue("Số thửa");
            h.createCell(2).setCellValue("Tờ bản đồ");
            h.createCell(3).setCellValue("Diện tích dự kiến thu hồi");
            h.createCell(4).setCellValue("Cột phụ");
            var r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("Mẫu Kiểm Thử");
            r1.createCell(1).setCellValue("08");
            r1.createCell(2).setCellValue("02");
            r1.createCell(3).setCellValue("100");
            r1.createCell(4).setCellValue("Ghi chú phụ");
            book.write(out);
        }

        AtomicInteger calls = new AtomicInteger(0);
        GeminiFieldParser configuredParser = new GeminiFieldParser(mapper, true, (sys, prompt, schema) -> {
            calls.incrementAndGet();
            throw new IOException("Simulated timeout");
        });
        OfficeReader reader = new OfficeReader(configuredParser);

        // 1. Default HTTP options (useAi = false): zero external AI calls!
        var safeRows = reader.read(xlsx, "opt-in-guard.xlsx", ImportOptions.httpDefaults());
        assertThat(calls.get()).isZero();
        assertThat(safeRows).hasSize(1);
        assertThat(safeRows.getFirst().values())
            .containsEntry("fullName", "Mẫu Kiểm Thử")
            .containsEntry("areaM2", "100")
            .doesNotContainKey("_aiParsed");

        // 2. Explicit opt-in (useAi = true) with timeout: falls back gracefully to standard POI data!
        var optInOpts = ImportOptions.httpDefaults().withDefaultUseAi(true);
        var optInExplicit = new ImportOptions(null, true, false, "KEEP", true, true, true, java.util.List.of());
        var fallbackRows = reader.read(xlsx, "opt-in-guard.xlsx", optInExplicit);
        assertThat(calls.get()).isGreaterThan(0);
        assertThat(fallbackRows).hasSize(1);
        assertThat(fallbackRows.getFirst().values())
            .containsEntry("fullName", "Mẫu Kiểm Thử")
            .containsEntry("parcelNo", "08")
            .containsEntry("mapSheet", "02")
            .containsEntry("areaM2", "100");
        assertThat(fallbackRows.getFirst().values().getOrDefault("_warnings", "")).contains("AI_UNAVAILABLE");
    }
}
