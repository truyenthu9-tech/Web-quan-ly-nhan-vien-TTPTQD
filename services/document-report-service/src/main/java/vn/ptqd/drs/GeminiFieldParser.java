package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.Normalizer;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

@Component
class GeminiFieldParser {
    private static final Logger log = LoggerFactory.getLogger(GeminiFieldParser.class);
    private static final int BATCH_SIZE = 20;
    private static final Pattern PLAIN_DECIMAL = Pattern.compile("^-?\\d+(?:\\.\\d+)?$");

    static final Set<String> ALLOWED_FIELDS = Set.of(
        "identityKey", "fullName", "address", "locality",
        "parcelNo", "mapSheet", "areaM2", "totalAreaM2", "remainingAreaM2",
        "landUse", "crops", "characteristics",
        "projectName", "processingStatus", "assignedEmployee"
    );

    static final Set<String> NUMERIC_FIELDS = Set.of("areaM2", "totalAreaM2", "remainingAreaM2");
    static final Set<String> CORE_DATA_FIELDS = Set.of("fullName", "parcelNo", "mapSheet", "areaM2");

    static final Map<String, String> FIELD_LABELS = Map.ofEntries(
        Map.entry("identityKey", "Mã hồ sơ / Mã người dân"),
        Map.entry("fullName", "Họ và tên"),
        Map.entry("address", "Địa chỉ"),
        Map.entry("locality", "Địa bàn"),
        Map.entry("parcelNo", "Số thửa"),
        Map.entry("mapSheet", "Tờ bản đồ"),
        Map.entry("areaM2", "Diện tích thu hồi"),
        Map.entry("totalAreaM2", "Tổng diện tích thửa"),
        Map.entry("remainingAreaM2", "Diện tích còn lại"),
        Map.entry("landUse", "Loại đất"),
        Map.entry("crops", "Hoa màu / Tài sản"),
        Map.entry("characteristics", "Đặc điểm / Văn bản"),
        Map.entry("projectName", "Dự án thực hiện"),
        Map.entry("processingStatus", "Trạng thái xử lý"),
        Map.entry("assignedEmployee", "Nhân viên phụ trách")
    );

    interface Transport {
        String generateJson(String systemInstruction, String userPrompt, Map<String, Object> responseSchema)
            throws IOException, InterruptedException;
    }

    record SourceRowInput(
        int rowIndex,
        String kind,
        Map<String, String> cells,
        String fullSourceText,
        Map<String, String> alreadyMapped
    ) {}

    record ParsedRowResult(
        int rowIndex,
        boolean isDataRow,
        Map<String, String> verbatimValues,
        Map<String, String> sourceSpans,
        List<String> warnings,
        List<String> issueDetails
    ) {}

    private final ObjectMapper mapper;
    private final boolean enabled;
    private final String apiKey;
    private final Transport transport;

    @Autowired
    GeminiFieldParser(
            ObjectMapper mapper,
            @Value("${drs.ai.enabled:false}") boolean enabled,
            @Value("${drs.ai.gemini.api-key:}") String configuredKey,
            @Value("${drs.ai.gemini.model:gemini-2.5-flash}") String model,
            @Value("${drs.ai.gemini.base-url:https://generativelanguage.googleapis.com}") String baseUrl,
            @Value("${drs.ai.gemini.timeout-seconds:30}") int timeoutSeconds) {
        this.mapper = mapper;
        this.apiKey = enabled ? resolveApiKey(configuredKey) : "";
        this.enabled = enabled && !this.apiKey.isBlank();
        this.transport = this.enabled ? new HttpGeminiTransport(mapper, this.apiKey, model, baseUrl, timeoutSeconds) : null;
    }

    GeminiFieldParser(ObjectMapper mapper, boolean enabled, Transport transport) {
        this.mapper = mapper;
        this.enabled = enabled && transport != null;
        this.apiKey = enabled ? "configured" : "";
        this.transport = transport;
    }

    static GeminiFieldParser disabled() {
        return new GeminiFieldParser(new ObjectMapper(), false, null);
    }

    boolean isConfigured() {
        return enabled && transport != null;
    }

    private static String resolveApiKey(String configured) {
        if (configured != null && !configured.isBlank()) return configured.strip();
        for (String envName : List.of("DRS_GEMINI_API_KEY", "GEMINI_API_KEY")) {
            String val = System.getenv(envName);
            if (val != null && !val.isBlank()) return val.strip();
        }
        return "";
    }

    Map<String, Integer> suggestColumnMapping(
            List<String> headers,
            List<List<String>> sampleRows,
            Map<String, Integer> existingMap) {
        if (!isConfigured() || headers == null || headers.isEmpty()) return Map.of();

        List<Map<String, Object>> headerItems = new ArrayList<>();
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i);
            if (h != null && !h.isBlank()) {
                headerItems.add(Map.of("colIndex", i, "headerText", h));
            }
        }
        if (headerItems.isEmpty()) return Map.of();

        List<List<String>> samples = new ArrayList<>();
        if (sampleRows != null) {
            for (int i = 0; i < Math.min(3, sampleRows.size()); i++) {
                samples.add(sampleRows.get(i));
            }
        }

        String systemPrompt = """
            Bạn là công cụ ánh xạ cột tài liệu thu hồi đất sang bộ trường đích cố định của hệ thống.
            Chỉ ánh xạ những cột thực sự khớp nghĩa với một trường trong danh sách ALLOWED_FIELDS.
            TUYỆT ĐỐI KHÔNG tự sửa đổi chữ trong headerText. Nếu cột không khớp trường nào, bỏ qua cột đó.
            Không ánh xạ đè lên các trường đã có trong existingMap.
            """;

        try {
            String payload = mapper.writeValueAsString(Map.of(
                "allowedFields", FIELD_LABELS,
                "existingMap", existingMap == null ? Map.of() : existingMap,
                "headers", headerItems,
                "sampleRows", samples
            ));
            String json = transport.generateJson(systemPrompt, payload, columnMappingSchema());
            JsonNode root = mapper.readTree(json);
            Map<String, Integer> suggested = new LinkedHashMap<>();
            for (JsonNode item : root.path("mappings")) {
                int colIndex = item.path("colIndex").asInt(-1);
                String field = item.path("targetField").asText("");
                String exactHeader = item.path("exactHeaderText").asText("");
                if (colIndex < 0 || colIndex >= headers.size()) continue;
                if (!ALLOWED_FIELDS.contains(field)) continue;
                if (existingMap != null && existingMap.containsKey(field)) continue;
                String actualHeader = normalizeNfc(headers.get(colIndex));
                if (exactHeader.isBlank() || !actualHeader.equals(normalizeNfc(exactHeader))) continue;
                suggested.putIfAbsent(field, colIndex);
            }
            return suggested;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            log.warn("Gemini column mapping interrupted; falling back to standard mapper");
            return Map.of();
        } catch (Exception ex) {
            log.warn("Gemini column mapping fallback: {}", ex.getClass().getSimpleName());
            return Map.of();
        }
    }

    Map<Integer, ParsedRowResult> extractAndVerifyRows(List<SourceRowInput> inputs) {
        Map<Integer, ParsedRowResult> results = new LinkedHashMap<>();
        if (inputs == null || inputs.isEmpty()) return results;

        if (!isConfigured()) {
            for (SourceRowInput in : inputs) {
                results.put(in.rowIndex(), unavailableResult(in, "Chưa cấu hình hoặc chưa bật Gemini API; hệ thống giữ nguyên kết quả đọc tiêu chuẩn."));
            }
            return results;
        }

        for (int start = 0; start < inputs.size(); start += BATCH_SIZE) {
            List<SourceRowInput> batch = inputs.subList(start, Math.min(start + BATCH_SIZE, inputs.size()));
            try {
                Map<Integer, ParsedRowResult> batchResult = callAndVerifyBatch(batch);
                for (SourceRowInput in : batch) {
                    ParsedRowResult parsed = batchResult.get(in.rowIndex());
                    if (parsed == null) {
                        results.put(in.rowIndex(), new ParsedRowResult(
                            in.rowIndex(),
                            true,
                            Map.of(),
                            Map.of(),
                            List.of("AI_UNAVAILABLE"),
                            List.of("Gemini không trả về kết quả phân tích cho dòng này; vui lòng rà soát thủ công.")
                        ));
                    } else {
                        results.put(in.rowIndex(), parsed);
                    }
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                log.warn("Gemini extraction interrupted at batch {}", start);
                for (SourceRowInput in : batch) {
                    results.put(in.rowIndex(), unavailableResult(in, "Phiên gọi Gemini API bị gián đoạn; đã chuyển về chế độ đọc tiêu chuẩn."));
                }
                break;
            } catch (Exception ex) {
                log.warn("Gemini extraction fallback for batch starting at {}: {}", start, ex.getClass().getSimpleName());
                for (SourceRowInput in : batch) {
                    results.put(in.rowIndex(), unavailableResult(in, "Gemini API tạm thời không phản hồi hoặc quá thời gian chờ; đã dùng bộ đọc tiêu chuẩn."));
                }
            }
        }
        return results;
    }

    private ParsedRowResult unavailableResult(SourceRowInput in, String message) {
        boolean wordParagraph = "WORD_PARAGRAPH".equals(in.kind());
        List<String> warns = wordParagraph ? List.of("NOT_FOUND", "AI_UNAVAILABLE") : List.of("AI_UNAVAILABLE");
        return new ParsedRowResult(
            in.rowIndex(),
            true,
            Map.of(),
            Map.of(),
            warns,
            List.of(message)
        );
    }

    private Map<Integer, ParsedRowResult> callAndVerifyBatch(List<SourceRowInput> batch) throws IOException, InterruptedException {
        String systemPrompt = """
            Bạn là bộ phân tích và bóc tách dữ liệu hồ sơ thu hồi đất (Excel và Word) sang các trường cố định của hệ thống.
            QUY TẮC NGHIÊM NGẶT BẮT BUỘC:
            1. KHÔNG ĐƯỢC TỰ Ý ĐỊNH DẠNG LẠI, không sửa chính tả, không đổi dấu phẩy thành dấu chấm, không thêm/bớt số 0, không bỏ đơn vị nếu nằm liền trong giá trị nguồn, không suy đoán hay tự bịa dữ liệu không có trong văn bản.
            2. Mỗi `value` bóc tách ra PHẢI LÀ CHUỖI CON NGUYÊN VĂN (exact character-for-character substring) có mặt y hệt trong `fullSourceText`. Sai dù chỉ 1 ký tự sẽ bị đánh dấu lỗi.
            3. `sourceSpan` là đoạn văn bản nguyên văn trong `fullSourceText` chứa `value` đó.
            4. Chỉ bóc tách vào các trường nằm trong danh sách ALLOWED_FIELDS:
               identityKey, fullName, address, locality, parcelNo, mapSheet, areaM2, totalAreaM2, remainingAreaM2, landUse, crops, characteristics, projectName, processingStatus, assignedEmployee.
            5. Trạng thái từng trường (`status`):
               - "OK": Tìm thấy rõ ràng, đọc được chính xác nguyên văn, đúng định dạng.
               - "NOT_FOUND": Trường cốt lõi (fullName, parcelNo, mapSheet, areaM2) không có trong dòng/đoạn dữ liệu này (khi đó value = null).
               - "INVALID_FORMAT": Giá trị có trong văn bản nhưng sai định dạng (vd diện tích chứa chữ/ký hiệu lạ hoặc dấu phẩy thay vì số thập phân chuẩn, số thửa không hợp lệ...). Giữ NGUYÊN VĂN `value` từ nguồn, không tự sửa, và giải thích ngắn tại `reason`.
               - "UNREADABLE": Ký tự bị vỡ font, lỗi mã, không thể nhận dạng chắc chắn.
            6. Nếu đoạn/dòng là tiêu đề văn bản, quốc hiệu, dòng ký tên, lời mở đầu hành chính không chứa hồ sơ hộ dân/thửa đất: đặt `isDataRow = false`. Ngược lại đặt `isDataRow = true`.
            7. Nếu có phần thông tin quan trọng trong `fullSourceText` (không phải chữ ký/từ nối) mà bạn không đọc được hoặc không nhận dạng được vào trường nào, liệt kê nguyên văn vào `unrecognizedSegments`.
            """;

        List<Map<String, Object>> rowPayloads = new ArrayList<>(batch.size());
        Map<Integer, SourceRowInput> byIndex = new LinkedHashMap<>();
        for (SourceRowInput in : batch) {
            byIndex.put(in.rowIndex(), in);
            rowPayloads.add(Map.of(
                "rowIndex", in.rowIndex(),
                "kind", in.kind(),
                "fullSourceText", in.fullSourceText(),
                "cells", in.cells(),
                "alreadyMapped", in.alreadyMapped()
            ));
        }

        String userPrompt = mapper.writeValueAsString(Map.of(
            "allowedFields", FIELD_LABELS,
            "rows", rowPayloads
        ));

        String responseJson = transport.generateJson(systemPrompt, userPrompt, rowExtractionSchema());
        JsonNode root = mapper.readTree(responseJson);
        Map<Integer, ParsedRowResult> out = new LinkedHashMap<>();

        for (JsonNode rowNode : root.path("rows")) {
            int rowIndex = rowNode.path("rowIndex").asInt(-1);
            SourceRowInput input = byIndex.get(rowIndex);
            if (input == null) continue;
            out.put(rowIndex, verifyRowNode(input, rowNode));
        }
        return out;
    }

    ParsedRowResult verifyRowNode(SourceRowInput input, JsonNode rowNode) {
        boolean isDataRow = rowNode.path("isDataRow").asBoolean(true);
        String sourceText = normalizeNfc(input.fullSourceText());

        Map<String, String> values = new LinkedHashMap<>();
        Map<String, String> spans = new LinkedHashMap<>();
        LinkedHashSet<String> warnings = new LinkedHashSet<>();
        List<String> details = new ArrayList<>();

        for (JsonNode fieldNode : rowNode.path("fields")) {
            String field = fieldNode.path("field").asText("").strip();
            if (!ALLOWED_FIELDS.contains(field)) continue;

            String rawVal = fieldNode.hasNonNull("value") ? normalizeNfc(fieldNode.get("value").asText()) : "";
            String span = fieldNode.hasNonNull("sourceSpan") ? normalizeNfc(fieldNode.get("sourceSpan").asText()) : "";
            String status = fieldNode.path("status").asText("OK").strip().toUpperCase(Locale.ROOT);
            String reason = fieldNode.hasNonNull("reason") ? fieldNode.get("reason").asText().strip() : "";
            String label = FIELD_LABELS.getOrDefault(field, field);

            if ("NOT_FOUND".equals(status)) {
                if (CORE_DATA_FIELDS.contains(field)) {
                    warnings.add("NOT_FOUND");
                    details.add("Không tìm thấy " + label + (reason.isEmpty() ? "" : " (" + reason + ")"));
                }
                continue;
            }
            if ("UNREADABLE".equals(status)) {
                warnings.add("UNREADABLE");
                details.add("Không đọc được " + label + (reason.isEmpty() ? "" : ": " + reason));
                if (!rawVal.isBlank() && sourceText.contains(rawVal)) {
                    values.put(field, rawVal);
                    if (!span.isBlank() && sourceText.contains(span)) spans.put(field, span);
                }
                continue;
            }
            if (rawVal.isBlank()) {
                if ("INVALID_FORMAT".equals(status)) {
                    warnings.add("INVALID_FORMAT");
                    details.add("Sai định dạng " + label + (reason.isEmpty() ? "" : ": " + reason));
                }
                continue;
            }

            boolean exactInSource = sourceText.contains(rawVal);
            boolean spanInSource = span.isBlank() || sourceText.contains(span);
            boolean valueInSpan = span.isBlank() || span.contains(rawVal);

            if (!exactInSource || !spanInSource || !valueInSpan) {
                warnings.add("CHAR_MISMATCH");
                details.add("Sai lệch ký tự tại " + label + ": AI đọc \"" + rawVal + "\" không khớp nguyên văn nguồn");
                if (!span.isBlank() && sourceText.contains(span)) {
                    values.put(field, span);
                    spans.put(field, span);
                } else {
                    values.put(field, rawVal);
                }
                continue;
            }

            values.put(field, rawVal);
            if (!span.isBlank()) spans.put(field, span);

            if ("INVALID_FORMAT".equals(status)) {
                warnings.add("INVALID_FORMAT");
                details.add("Sai định dạng " + label + ": \"" + rawVal + "\"" + (reason.isEmpty() ? "" : " (" + reason + ")"));
            } else if (NUMERIC_FIELDS.contains(field) && !isValidPlainDecimal(rawVal)) {
                warnings.add("INVALID_FORMAT");
                details.add("Sai định dạng số tại " + label + ": \"" + rawVal + "\" (giữ nguyên văn để kiểm tra)");
            }
        }

        for (JsonNode segNode : rowNode.path("unrecognizedSegments")) {
            String seg = segNode.asText("").strip();
            if (!seg.isEmpty()) {
                warnings.add("UNREADABLE");
                details.add("Không nhận dạng được đoạn: \"" + seg + "\"");
            }
        }

        if (isDataRow) {
            Set<String> presentKeys = new HashSet<>(values.keySet());
            if (input.alreadyMapped() != null) {
                input.alreadyMapped().forEach((k, v) -> {
                    if (v != null && !v.isBlank()) presentKeys.add(k);
                });
            }
            for (String core : CORE_DATA_FIELDS) {
                if (!presentKeys.contains(core)) {
                    warnings.add("NOT_FOUND");
                    String label = FIELD_LABELS.getOrDefault(core, core);
                    String msg = "Không tìm thấy " + label;
                    if (details.stream().noneMatch(d -> d.contains(label))) {
                        details.add(msg);
                    }
                }
            }
        } else if (!warnings.isEmpty()) {
            isDataRow = true;
        }

        return new ParsedRowResult(
            input.rowIndex(),
            isDataRow,
            values,
            spans,
            new ArrayList<>(warnings),
            details
        );
    }

    static boolean isValidPlainDecimal(String val) {
        if (val == null || val.isBlank()) return false;
        String trimmed = val.strip();
        if (!PLAIN_DECIMAL.matcher(trimmed).matches()) return false;
        try {
            return new BigDecimal(trimmed).signum() >= 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static String normalizeNfc(String text) {
        return text == null ? "" : Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    private static Map<String, Object> columnMappingSchema() {
        return Map.of(
            "type", "OBJECT",
            "required", List.of("mappings"),
            "properties", Map.of(
                "mappings", Map.of(
                    "type", "ARRAY",
                    "items", Map.of(
                        "type", "OBJECT",
                        "required", List.of("colIndex", "targetField", "exactHeaderText"),
                        "properties", Map.of(
                            "colIndex", Map.of("type", "INTEGER"),
                            "targetField", Map.of("type", "STRING"),
                            "exactHeaderText", Map.of("type", "STRING")
                        )
                    )
                )
            )
        );
    }

    private static Map<String, Object> rowExtractionSchema() {
        Map<String, Object> fieldSchema = Map.of(
            "type", "OBJECT",
            "required", List.of("field", "status"),
            "properties", Map.of(
                "field", Map.of("type", "STRING"),
                "value", Map.of("type", "STRING", "nullable", true),
                "sourceSpan", Map.of("type", "STRING", "nullable", true),
                "status", Map.of("type", "STRING", "enum", List.of("OK", "NOT_FOUND", "INVALID_FORMAT", "UNREADABLE")),
                "reason", Map.of("type", "STRING", "nullable", true)
            )
        );
        Map<String, Object> rowSchema = Map.of(
            "type", "OBJECT",
            "required", List.of("rowIndex", "isDataRow", "fields", "unrecognizedSegments"),
            "properties", Map.of(
                "rowIndex", Map.of("type", "INTEGER"),
                "isDataRow", Map.of("type", "BOOLEAN"),
                "fields", Map.of("type", "ARRAY", "items", fieldSchema),
                "unrecognizedSegments", Map.of("type", "ARRAY", "items", Map.of("type", "STRING"))
            )
        );
        return Map.of(
            "type", "OBJECT",
            "required", List.of("rows"),
            "properties", Map.of(
                "rows", Map.of("type", "ARRAY", "items", rowSchema)
            )
        );
    }

    static class HttpGeminiTransport implements Transport {
        private final ObjectMapper mapper;
        private final String apiKey;
        private final String model;
        private final String baseUrl;
        private final Duration timeout;
        private final HttpClient http;

        HttpGeminiTransport(ObjectMapper mapper, String apiKey, String model, String baseUrl, int timeoutSeconds) {
            this.mapper = mapper;
            this.apiKey = apiKey;
            this.model = model;
            this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
            this.timeout = Duration.ofSeconds(Math.max(5, timeoutSeconds));
            this.http = HttpClient.newBuilder().connectTimeout(this.timeout).build();
        }

        @Override
        public String generateJson(String systemInstruction, String userPrompt, Map<String, Object> responseSchema)
                throws IOException, InterruptedException {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemInstruction))));
            body.put("contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))));
            body.put("generationConfig", Map.of(
                "temperature", 0.0,
                "response_mime_type", "application/json",
                "response_schema", responseSchema
            ));

            String requestJson = mapper.writeValueAsString(body);
            URI uri = URI.create(baseUrl + "/v1beta/models/" + model + ":generateContent");
            HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 429 || response.statusCode() == 503) {
                Thread.sleep(1000);
                response = http.send(request, HttpResponse.BodyHandlers.ofString());
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("HTTP " + response.statusCode() + " từ Gemini API");
            }
            JsonNode root = mapper.readTree(response.body());
            JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
            if (textNode.isMissingNode() || textNode.asText().isBlank()) {
                throw new IOException("Gemini API trả về nội dung rỗng");
            }
            return textNode.asText();
        }
    }
}
