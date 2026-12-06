package vn.ptqd.drs;

import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.hssf.OldExcelFormatException;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.openxml4j.opc.*;
import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.Entry;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.util.RecordFormatException;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.io.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.*;

import static vn.ptqd.drs.Remote.error;

@Component
class OfficeReader implements DocumentExtractor {
    private static final int MAX_ROWS = 5000, MAX_COLUMNS = 64, MAX_SCAN_COLUMNS = 256;
    private static final Pattern EXCEL_ERROR_TEXT = Pattern.compile("^#(?:REF!|VALUE!|NAME\\?|N/A|DIV/0!|NUM!|NULL!|ERROR!)$", Pattern.CASE_INSENSITIVE);
    private final GeminiFieldParser gemini;
    private final long maxExpandedBytes;

    OfficeReader() {
        this(GeminiFieldParser.disabled());
    }

    OfficeReader(GeminiFieldParser gemini) {
        this(gemini,"64MB");
    }

    @Autowired
    OfficeReader(GeminiFieldParser gemini,@Value("${drs.office.max-expanded-size}") String expandedSize) {
        this.gemini = gemini == null ? GeminiFieldParser.disabled() : gemini;
        this.maxExpandedBytes = DataSize.parse(expandedSize).toBytes();
        if(maxExpandedBytes<1) throw new IllegalArgumentException("Invalid Office expanded size limit");
    }

    private static final String HYPERLINK_RELATIONSHIP = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink";
    private static final String EXTERNAL_LINK_PATH_RELATIONSHIP = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/externalLinkPath";
    private static final Pattern PARCEL_AND_SHEET = Pattern.compile("(?iu)^\\s*thửa\\s+(.+?)\\s*,\\s*tờ(?:\\s+bản\\s+đồ)?\\s+(\\S+)\\s*$");
    private static final Pattern AREA = Pattern.compile("(?iu)^\\s*(-?\\d+(?:\\.\\d{3})*(?:,\\d+)?|-?\\d+(?:\\.\\d+)?)(?:\\s*m[²2])?(?:\\s*\\(.*\\))?\\s*$");
    private static final Pattern TDP_SUFFIX = Pattern.compile("(?iu)\\((TDP\\s+[^)]+)\\)\\s*$");
    private static final Pattern LETTER_GUIDE_CELL = Pattern.compile("^[A-Z](?:=[A-Z+]+)?$");
    private static final Pattern FOOTER_START = Pattern.compile("(?iu)^(?:tổng(?:\\s+cộng)?|cộng|người\\s+lập|đơn\\s+vị\\s+đo\\s+đạc|phòng\\s+kinh\\s+tế|tm\\.?\\s*ubnd|xác\\s+nhận\\s+của|cán\\s+bộ\\s+ki[ểệ]m\\s+đếm|đại\\s+diện|hưng\\s+hà,\\s*ngày|ngày\\s+.*tháng\\s+.*năm|\\(ký|chúng\\s+tôi\\s+xác\\s+định).*");
    private static final Pattern CO_OWNER_CONTAINER = Pattern.compile("(?iu)^đồng\\s+sử\\s+dụng$");
    private static final Pattern PUBLIC_OWNER = Pattern.compile("(?iu)^ubnd\\s*xã(?:\\s+.*)?$");
    private static final Pattern LOCALITY_VALUE = Pattern.compile("(?iu)^(?:thôn|tdp|tổ\\s+dân\\s+phố|xóm|khu)\\s+.+$");
    private static final Pattern ZERO_PADDED_FORMAT = Pattern.compile("^0+$");

    private static final Map<String, String> EXACT_HEADERS = Map.ofEntries(
        Map.entry("identitykey", "identityKey"), Map.entry("mã định danh nội bộ", "identityKey"),
        Map.entry("mã người dân", "identityKey"), Map.entry("mã hồ sơ", "identityKey"),
        Map.entry("fullname", "fullName"), Map.entry("họ tên", "fullName"),
        Map.entry("họ và tên", "fullName"), Map.entry("họ tên chủ sử dụng đất", "fullName"),
        Map.entry("họ tên chủ sử dụng", "fullName"), Map.entry("họ và tên người sử dụng đất", "fullName"),
        Map.entry("chủ sử dụng", "fullName"),
        Map.entry("address", "address"), Map.entry("địa chỉ", "address"), Map.entry("địa chỉ (thôn)", "address"),
        Map.entry("parcelno", "parcelNo"), Map.entry("số thửa", "parcelNo"),
        Map.entry("số thửa đất", "parcelNo"), Map.entry("thửa đất số", "parcelNo"), Map.entry("thửa số", "parcelNo"),
        Map.entry("số hiệu thửa đất", "parcelNo"),
        Map.entry("mapsheet", "mapSheet"), Map.entry("số tờ bản đồ", "mapSheet"),
        Map.entry("số tờ", "mapSheet"), Map.entry("tờ bản đồ", "mapSheet"),
        Map.entry("trích đo số", "mapSheet"), Map.entry("số trích đo", "mapSheet"),
        Map.entry("locality", "locality"), Map.entry("địa bàn", "locality"),
        Map.entry("aream2", "areaM2"), Map.entry("diện tích dự kiến thu hồi", "areaM2"),
        Map.entry("tổng diện tích quy hoạch dự án (m2)", "areaM2"),
        Map.entry("tổng diện tích quy hoạch dự án (m²)", "areaM2"),
        Map.entry("diện tích quy hoạch dự án (m2)", "areaM2"),
        Map.entry("diện tích quy hoạch dự án (m²)", "areaM2"),
        Map.entry("landuse", "landUse"), Map.entry("mục đích sử dụng", "landUse"), Map.entry("loại đất", "landUse"),
        Map.entry("crops", "crops"), Map.entry("hoa màu", "crops"),
        Map.entry("characteristics", "characteristics"), Map.entry("đặc điểm", "characteristics"),
        Map.entry("ghi chú", "characteristics"), Map.entry("văn bản / nguồn công khai", "characteristics"),
        Map.entry("nguồn công khai", "characteristics"), Map.entry("văn bản", "characteristics"),
        Map.entry("dự án thực hiện", "projectName"), Map.entry("projectname", "projectName"),
        Map.entry("trạng thái xử lý", "processingStatus"), Map.entry("trạng thái", "processingStatus"),
        Map.entry("processingstatus", "processingStatus"),
        Map.entry("assignedemployee", "assignedEmployee"), Map.entry("assignee", "assignedEmployee"),
        Map.entry("nhân viên phụ trách", "assignedEmployee"), Map.entry("người phụ trách", "assignedEmployee"),
        Map.entry("phụ trách", "assignedEmployee")
    );

    private record TableSource(
        int index,
        String name,
        List<List<String>> rows,
        List<List<String>> locators,
        List<CellRangeAddress> mergedRegions,
        String preamble
    ) {}

    private record ParsedHeader(
        int headerRowIndex,
        int headerRowsCount,
        int dataStartRowIndex,
        List<String> labels,
        List<String> mappedFields,
        Map<String, Integer> fieldToCol,
        String profile,
        boolean aiMapped
    ) {}

    private record ExtractedRow(
        Draft draft,
        int rowNumber,
        List<String> warnings,
        boolean publicLand,
        boolean inherited,
        boolean coOwned
    ) {}

    private record SheetExtraction(
        ImportInspection.SheetReport report,
        List<Draft> drafts,
        boolean aiMapped
    ) {}

    private FileMagic detectMagic(Path file) {
        try (var bis = new BufferedInputStream(Files.newInputStream(file))) {
            return FileMagic.valueOf(bis);
        } catch (IOException ex) {
            throw error(415, "Không đọc được định dạng tệp");
        }
    }

    @Override
    public void check(Path file, String name) throws IOException {
        String ext = name.toLowerCase(Locale.ROOT);
        if (ext.endsWith(".xlsx") || ext.endsWith(".xls")) {
            FileMagic magic = detectMagic(file);
            if (magic == FileMagic.OOXML) {
                checkOoxml(file, ".xlsx");
            } else if (magic == FileMagic.OLE2) {
                checkLegacyXls(file);
            } else {
                throw error(415, "Loại tệp không khớp nội dung");
            }
        } else if (ext.endsWith(".docx")) {
            if (detectMagic(file) == FileMagic.OLE2) {
                throw error(415, "Định dạng .doc cũ chưa được hỗ trợ, vui lòng lưu lại thành .docx");
            }
            checkOoxml(file, ext);
        } else if (ext.endsWith(".csv")) {
            checkCsv(file);
        } else {
            throw error(415, "Cần tệp DOCX, XLSX, XLS hoặc CSV");
        }
    }

    private void checkOoxml(Path file, String ext) throws IOException {
        String required = ext.endsWith(".xlsx") ? "xl/workbook.xml" : "word/document.xml";
        try (var zip = new ZipFile(file.toFile())) {
            if (zip.getEntry(required) == null || zip.getEntry("[Content_Types].xml") == null) {
                throw error(415, "Loại tệp không khớp nội dung");
            }
            if (zip.size() > 4000) throw error(422, "Cấu trúc tệp vượt giới hạn");
            byte[] buffer = new byte[8192];
            long total = 0;
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                String part = entry.getName().toLowerCase(Locale.ROOT);
                if (part.contains("vbaproject") || part.contains("/embeddings/")) {
                    throw error(422, "Tệp có nội dung ngoài phạm vi cho phép");
                }
                try (var input = zip.getInputStream(entry)) {
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (count > maxExpandedBytes - total) throw error(413, "Tệp Office vượt giới hạn giải nén");
                        total += count;
                    }
                }
            }
        } catch (ZipException ex) {
            throw error(415, "Tệp Office không hợp lệ");
        }
        try (var pkg = OPCPackage.open(file.toFile(), PackageAccess.READ)) {
            for (var rel : pkg.getRelationships()) rejectExternal(rel);
            for (var part : pkg.getParts()) {
                if (part.getContentType().toLowerCase(Locale.ROOT).contains("macroenabled")) throw error(422, "Tệp chứa macro");
                if (!part.isRelationshipPart()) for (var rel : part.getRelationships()) rejectExternal(rel);
            }
        } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException | POIXMLException ex) {
            throw error(415, "Gói Office không hợp lệ");
        }
    }

    private void checkLegacyXls(Path file) throws IOException {
        try (var bis = new BufferedInputStream(Files.newInputStream(file))) {
            if (FileMagic.valueOf(bis) != FileMagic.OLE2) {
                throw error(415, "Tệp XLS không đúng định dạng");
            }
        }
        try (var fs = new POIFSFileSystem(file.toFile(), true)) {
            DirectoryNode root = fs.getRoot();
            if (root.hasEntry("EncryptedPackage") || root.hasEntry("EncryptionInfo")) {
                throw error(422, "Không hỗ trợ tệp đặt mật khẩu");
            }
            if (containsMacroStorage(root)) {
                throw error(422, "Tệp chứa macro");
            }
        } catch (IOException ex) {
            throw error(415, "Không đọc được tệp XLS");
        }
    }

    private boolean containsMacroStorage(DirectoryNode dir) {
        for (Entry entry : dir) {
            String n = entry.getName().toLowerCase(Locale.ROOT);
            if (n.contains("vba") || n.equals("macros")) return true;
            if (entry instanceof DirectoryNode sub && containsMacroStorage(sub)) return true;
        }
        return false;
    }

    private void checkCsv(Path file) throws IOException {
        if (Files.size(file) > 8L * 1024 * 1024) throw error(413, "Kích thước tệp vượt giới hạn");
        byte[] head = Files.readAllBytes(file);
        for (int i = 0; i < Math.min(head.length, 4096); i++) {
            if (head[i] == 0) throw error(415, "Tệp CSV chứa dữ liệu nhị phân");
        }
    }

    private void rejectExternal(PackageRelationship r) {
        if (r.getTargetMode() != TargetMode.EXTERNAL) return;
        String relType = r.getRelationshipType();
        if (EXTERNAL_LINK_PATH_RELATIONSHIP.equals(relType)) return;
        String target = r.getTargetURI().toString().toLowerCase(Locale.ROOT);
        if (HYPERLINK_RELATIONSHIP.equals(relType) &&
            (target.startsWith("https://") || target.startsWith("http://") || target.startsWith("mailto:"))) return;
        throw error(422, "Tệp có liên kết ngoài không được hỗ trợ");
    }

    @Override
    public List<Draft> read(Path file, String originalName, ImportOptions options) throws IOException {
        ImportOptions opts = options == null ? ImportOptions.defaults() : options;
        check(file, originalName);
        List<TableSource> tables = loadTables(file, originalName);
        List<Draft> all = new ArrayList<>();
        for (TableSource table : tables) {
            ImportOptions.SheetConfig cfg = opts.forSheet(table.index(), table.name());
            if (cfg != null && Boolean.FALSE.equals(cfg.selected())) continue;
            SheetExtraction extracted = extractSheet(table, opts, false);
            if (extracted == null) continue;
            boolean selected = cfg != null && cfg.selected() != null
                ? cfg.selected()
                : extracted.report().recommendedSelected();
            if (!selected) continue;
            for (Draft d : extracted.drafts()) {
                if (all.size() >= MAX_ROWS) throw error(422, "Quá nhiều dòng");
                if (extracted.aiMapped()) {
                    var values = new LinkedHashMap<>(d.values());
                    values.put("_aiParsed", "true");
                    all.add(new Draft(d.source(), d.raw(), values));
                } else {
                    all.add(d);
                }
            }
        }
        if (all.isEmpty()) throw error(422, "Không tìm thấy dòng có dữ liệu phù hợp");
        return all;
    }

    @Override
    public ImportInspection inspect(Path file, String originalName, ImportOptions options) throws IOException {
        ImportOptions opts = options == null ? ImportOptions.defaults() : options;
        check(file, originalName);
        List<TableSource> tables = loadTables(file, originalName);
        List<ImportInspection.SheetReport> reports = new ArrayList<>();
        for (TableSource table : tables) {
            ImportOptions.SheetConfig cfg = opts.forSheet(table.index(), table.name());
            ImportOptions previewOptions = cfg != null && Boolean.FALSE.equals(cfg.selected())
                ? opts.withUseAi(false) : opts;
            SheetExtraction extracted = extractSheet(table, previewOptions, true);
            if (extracted != null) reports.add(extracted.report());
        }
        if (reports.isEmpty()) throw error(422, "Không tìm thấy bảng dữ liệu trong tệp");
        String ext = originalName.toLowerCase(Locale.ROOT);
        String type = ext.endsWith(".xlsx") ? "XLSX" : ext.endsWith(".xls") ? "XLS" : ext.endsWith(".docx") ? "DOCX" : "CSV";
        boolean aiAvail = gemini.isConfigured();
        boolean aiActive = aiAvail && Boolean.TRUE.equals(opts.useAi());
        return new ImportInspection(originalName, type, aiAvail, aiActive, reports);
    }

    private List<TableSource> loadTables(Path file, String originalName) throws IOException {
        String ext = originalName.toLowerCase(Locale.ROOT);
        if (ext.endsWith(".xlsx") || ext.endsWith(".xls")) {
            FileMagic magic = detectMagic(file);
            try {
                if (magic == FileMagic.OOXML) {
                    try (var stream = Files.newInputStream(file); var wb = new XSSFWorkbook(stream)) {
                        return loadWorkbookTables(wb);
                    }
                }
                if (magic == FileMagic.OLE2) {
                    try (var stream = Files.newInputStream(file); var wb = new HSSFWorkbook(stream)) {
                        return loadWorkbookTables(wb);
                    }
                }
                throw error(415, "Loại tệp không khớp nội dung");
            } catch (EncryptedDocumentException ex) {
                throw error(422, "Không hỗ trợ tệp đặt mật khẩu");
            } catch (OldExcelFormatException ex) {
                throw error(415, "Định dạng Excel quá cũ chưa được hỗ trợ, vui lòng lưu lại thành .xlsx");
            } catch (POIXMLException | RecordFormatException | IllegalArgumentException ex) {
                throw error(415, "Không đọc được tệp Excel");
            }
        }
        if (ext.endsWith(".docx")) {
            try {
                return loadDocxTables(file);
            } catch (EncryptedDocumentException ex) {
                throw error(422, "Không hỗ trợ tệp đặt mật khẩu");
            } catch (POIXMLException | RecordFormatException | IllegalArgumentException ex) {
                throw error(415, "Không đọc được tệp Word");
            }
        }
        return loadCsvTable(file);
    }

    private List<TableSource> loadWorkbookTables(Workbook wb) {
        DataFormatter fmt = new DataFormatter(Locale.ROOT);
        List<TableSource> tables = new ArrayList<>();
        int index = 0;
        for (Sheet sh : wb) {
            List<List<String>> rows = new ArrayList<>();
            List<List<String>> locs = new ArrayList<>();
            StringBuilder preamble = new StringBuilder();
            int maxRow = sh.getLastRowNum();
            for (int r = 0; r <= maxRow; r++) {
                Row row = sh.getRow(r);
                if (row == null) {
                    rows.add(List.of());
                    locs.add(List.of());
                    continue;
                }
                int count = Math.min(Math.max(0, row.getLastCellNum()), MAX_SCAN_COLUMNS);
                List<String> values = new ArrayList<>(count);
                List<String> loc = new ArrayList<>(count);
                int lastNonBlank = -1;
                for (int c = 0; c < count; c++) {
                    Cell cell = row.getCell(c);
                    String val = formatExcelCell(cell, fmt);
                    values.add(val);
                    loc.add(sh.getSheetName() + "!" + new CellReference(r, c).formatAsString());
                    if (!val.isBlank()) {
                        lastNonBlank = c;
                        if (r < 12) preamble.append(val).append(' ');
                    }
                }
                int trimmedCount = lastNonBlank + 1;
                if (trimmedCount > MAX_COLUMNS) throw error(422, "Quá nhiều cột");
                rows.add(new ArrayList<>(values.subList(0, trimmedCount)));
                locs.add(new ArrayList<>(loc.subList(0, trimmedCount)));
            }
            if (rows.stream().anyMatch(r -> r.stream().anyMatch(s -> !s.isBlank()))) {
                tables.add(new TableSource(index++, sh.getSheetName(), rows, locs, sh.getMergedRegions(), preamble.toString()));
            }
        }
        return tables;
    }

    private String formatExcelCell(Cell cell, DataFormatter fmt) {
        if (cell == null) return "";
        CellType type = cell.getCellType();
        CellType valueType = type == CellType.FORMULA ? cell.getCachedFormulaResultType() : type;
        if (valueType == CellType.NUMERIC) {
            if (DateUtil.isCellDateFormatted(cell)) {
                return fmt.formatCellValue(cell);
            }
            String formatStr = cell.getCellStyle() != null ? Objects.toString(cell.getCellStyle().getDataFormatString(), "") : "";
            if (ZERO_PADDED_FORMAT.matcher(formatStr.strip()).matches()) {
                return fmt.formatCellValue(cell);
            }
            double num = cell.getNumericCellValue();
            if (Double.isNaN(num) || Double.isInfinite(num)) return "";
            if (Math.abs(num) < 1e-7) return "0";
            BigDecimal bd = BigDecimal.valueOf(num).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
            return bd.scale() < 0 ? bd.setScale(0, RoundingMode.UNNECESSARY).toPlainString() : bd.toPlainString();
        }
        if (type == CellType.FORMULA) {
            if (valueType == CellType.STRING) return cell.getStringCellValue();
            if (valueType == CellType.BOOLEAN) return Boolean.toString(cell.getBooleanCellValue());
            if (valueType == CellType.ERROR) {
                try {
                    return FormulaError.forInt(cell.getErrorCellValue()).getString();
                } catch (IllegalArgumentException ex) {
                    return "#ERROR!";
                }
            }
        }
        if (type == CellType.ERROR) {
            try {
                return FormulaError.forInt(cell.getErrorCellValue()).getString();
            } catch (IllegalArgumentException ex) {
                return "#ERROR!";
            }
        }
        return fmt.formatCellValue(cell);
    }

    private List<TableSource> loadDocxTables(Path file) throws IOException {
        List<TableSource> tables = new ArrayList<>();
        try (var stream = Files.newInputStream(file); var doc = new XWPFDocument(stream)) {
            StringBuilder preamble = new StringBuilder();
            for (var p : doc.getParagraphs()) {
                if (!p.getText().isBlank()) preamble.append(p.getText()).append('\n');
            }
            int tableNo = 0;
            for (var tbl : doc.getTables()) {
                tableNo++;
                List<List<String>> rows = new ArrayList<>();
                List<List<String>> locs = new ArrayList<>();
                int rowNo = 0;
                for (var row : tbl.getRows()) {
                    rowNo++;
                    List<XWPFTableCell> cells = row.getTableCells();
                    if (cells.size() > MAX_COLUMNS) throw error(422, "Quá nhiều cột");
                    List<String> vals = new ArrayList<>(cells.size());
                    List<String> loc = new ArrayList<>(cells.size());
                    for (int c = 0; c < cells.size(); c++) {
                        vals.add(cells.get(c).getText());
                        loc.add("table/" + tableNo + "/row/" + rowNo + "/cell/" + (c + 1));
                    }
                    rows.add(vals);
                    locs.add(loc);
                }
                if (!rows.isEmpty()) {
                    tables.add(new TableSource(tableNo - 1, "Bảng " + tableNo, rows, locs, List.of(), preamble.toString()));
                }
            }
            if (tables.isEmpty()) {
                List<List<String>> rows = new ArrayList<>();
                List<List<String>> locs = new ArrayList<>();
                rows.add(List.of("text"));
                locs.add(List.of("paragraph/0"));
                int n = 0;
                for (var paragraph : doc.getParagraphs()) {
                    n++;
                    if (!paragraph.getText().isBlank()) {
                        rows.add(List.of(paragraph.getText()));
                        locs.add(List.of("paragraph/" + n));
                    }
                }
                if (rows.size() > 1) {
                    tables.add(new TableSource(0, "Văn bản Word", rows, locs, List.of(), ""));
                }
            }
        }
        return tables;
    }

    private List<TableSource> loadCsvTable(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        String content = decodeCsvBytes(bytes);
        if (content.startsWith("\uFEFF")) content = content.substring(1);
        char delimiter = detectCsvDelimiter(content);
        List<List<String>> parsed = parseCsvRecords(content, delimiter);
        List<List<String>> rows = new ArrayList<>();
        List<List<String>> locs = new ArrayList<>();
        for (int r = 0; r < parsed.size(); r++) {
            List<String> rec = parsed.get(r);
            if (rec.size() > MAX_COLUMNS) throw error(422, "Quá nhiều cột");
            List<String> loc = new ArrayList<>(rec.size());
            for (int c = 0; c < rec.size(); c++) {
                loc.add("CSV!" + new CellReference(r, c).formatAsString());
            }
            rows.add(rec);
            locs.add(loc);
        }
        if (rows.isEmpty()) return List.of();
        return List.of(new TableSource(0, "CSV", rows, locs, List.of(), ""));
    }

    private String decodeCsvBytes(byte[] bytes) {
        if (bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB && bytes[2] == (byte) 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    private char detectCsvDelimiter(String content) {
        int commas = 0, semis = 0, lines = 0;
        boolean inQuotes = false, lineHasContent = false;
        int limit = Math.min(content.length(), 4000);
        for (int i = 0; i < limit; i++) {
            char ch = content.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
                lineHasContent = true;
            } else if (!inQuotes) {
                if (ch == ',') { commas++; lineHasContent = true; }
                else if (ch == ';') { semis++; lineHasContent = true; }
                else if (ch == '\n') {
                    if (lineHasContent) {
                        lines++;
                        lineHasContent = false;
                        if (lines >= 15 && (commas + semis) > 0) break;
                    }
                } else if (!Character.isWhitespace(ch)) {
                    lineHasContent = true;
                }
            }
        }
        return semis > commas ? ';' : ',';
    }

    private List<List<String>> parseCsvRecords(String content, char delimiter) {
        List<List<String>> records = new ArrayList<>();
        List<String> current = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < content.length(); i++) {
            char ch = content.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < content.length() && content.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == delimiter) {
                    current.add(cell.toString());
                    cell.setLength(0);
                } else if (ch == '\r' || ch == '\n') {
                    if (ch == '\r' && i + 1 < content.length() && content.charAt(i + 1) == '\n') i++;
                    current.add(cell.toString());
                    cell.setLength(0);
                    records.add(current);
                    if (records.size() > MAX_ROWS + 50) throw error(422, "Quá nhiều dòng");
                    current = new ArrayList<>();
                } else {
                    cell.append(ch);
                }
            }
        }
        if (cell.length() > 0 || !current.isEmpty()) {
            current.add(cell.toString());
            records.add(current);
        }
        return records;
    }

    private SheetExtraction extractSheet(TableSource rawTable, ImportOptions opts, boolean previewMode) {
        if (rawTable.rows().isEmpty()) return null;

        boolean tcvn3Detected = detectTcvn3(rawTable);
        ImportOptions.SheetConfig cfg = opts.forSheet(rawTable.index(), rawTable.name());
        boolean decodeTcvn3 = cfg != null && cfg.decodeTcvn3() != null
            ? cfg.decodeTcvn3()
            : (opts.decodeTcvn3() != null ? opts.decodeTcvn3() : tcvn3Detected);

        List<List<String>> rows = convertRows(rawTable.rows(), decodeTcvn3);
        String preamble = Tcvn3Converter.toUnicode(rawTable.preamble(), decodeTcvn3);

        ParsedHeader header = analyzeHeader(rows, rawTable.mergedRegions(), preamble, opts, cfg);
        if (header == null) return null;

        String profile = cfg != null && cfg.profile() != null && !cfg.profile().isBlank() && !"AUTO".equalsIgnoreCase(cfg.profile())
            ? cfg.profile().toUpperCase(Locale.ROOT)
            : header.profile();

        boolean isPortfolio = "PROJECT_PORTFOLIO".equals(profile);
        boolean isSummary = "SUMMARY_ONLY".equals(profile);

        List<String> sheetWarnings = new ArrayList<>();
        if (tcvn3Detected) {
            sheetWarnings.add(decodeTcvn3
                ? "Phát hiện bảng mã TCVN3 (ABC) — đã tự động chuyển sang Unicode."
                : "Phát hiện ký tự mã TCVN3 nhưng đang tắt chuyển đổi.");
        }
        if (isPortfolio) {
            sheetWarnings.add("Đây là bảng Danh mục dự án GPMB (cấp phòng/tổ) — mặc định bỏ qua khi nhân viên nhập danh sách hộ dân.");
        } else if (isSummary) {
            sheetWarnings.add("Đây là Bảng tổng hợp số liệu — mặc định bỏ qua vì không chứa từng hộ/thửa chi tiết.");
        }
        if ("ASSET_INVENTORY".equals(profile) && !header.fieldToCol().containsKey("mapSheet")) {
            sheetWarnings.add("Bảng kiểm đếm chưa có cột Tờ bản đồ; hãy đối chiếu kỹ nếu dữ liệu bị lệch dòng hoặc thiếu tờ.");
        }

        List<ExtractedRow> extracted = (isPortfolio || isSummary)
            ? List.of()
            : extractDataRows(rows, rawTable.locators(), rawTable.mergedRegions(), header, profile, opts, decodeTcvn3);
        if (!extracted.isEmpty()) {
            extracted = enrichWithGemini(extracted, rawTable.name(), header, opts, previewMode);
        }

        boolean recommendedSelected = !(isPortfolio && opts.excludePortfolioEnabled()) && !isSummary
            && !extracted.isEmpty()
            && (header.fieldToCol().containsKey("fullName")
                || header.fieldToCol().containsKey("parcelNo")
                || header.fieldToCol().containsKey("identityKey")
                || header.fieldToCol().containsKey("locality")
                || header.fieldToCol().containsKey("parcelAndSheet")
                || header.labels().stream().anyMatch(l -> "text".equalsIgnoreCase(l)));

        int coOwned = 0, publicLand = 0, warningsCount = 0, negativeArea = 0;
        for (ExtractedRow er : extracted) {
            if (er.coOwned()) coOwned++;
            if (er.publicLand()) publicLand++;
            if (!er.warnings().isEmpty()) warningsCount++;
            if (er.warnings().contains("NEGATIVE_AREA")) negativeArea++;
        }
        if (negativeArea > 0) {
            sheetWarnings.add("Phát hiện " + negativeArea + " dòng có số liệu diện tích âm trong file gốc.");
        }
        if (extracted.stream().anyMatch(er -> er.warnings().contains("POSSIBLE_ROW_SHIFT"))) {
            sheetWarnings.add("Cảnh báo: phát hiện dấu hiệu lệch hàng giữa cột Họ tên và cột Thửa/Diện tích.");
        }
        if (Boolean.TRUE.equals(opts.useAi()) && !gemini.isConfigured()) {
            sheetWarnings.add("Chưa cấu hình hoặc chưa bật Gemini API trên máy chủ — hệ thống đã tự động dùng bộ đọc tiêu chuẩn.");
        }

        List<ImportInspection.ColumnInfo> colInfos = new ArrayList<>();
        for (int c = 0; c < header.labels().size(); c++) {
            String mapped = c < header.mappedFields().size() ? header.mappedFields().get(c) : null;
            colInfos.add(new ImportInspection.ColumnInfo(c, CellReference.convertNumToColString(c), header.labels().get(c), mapped));
        }

        List<ImportInspection.PreviewRow> previewRows = new ArrayList<>();
        if (previewMode) {
            int limit = Math.min(10, extracted.size());
            for (int i = 0; i < limit; i++) {
                ExtractedRow er = extracted.get(i);
                previewRows.add(new ImportInspection.PreviewRow(
                    er.rowNumber(), er.draft().values(), er.warnings(), er.publicLand(), er.inherited()));
            }
        }

        var report = new ImportInspection.SheetReport(
            rawTable.index(),
            rawTable.name(),
            profile,
            profileLabel(profile),
            recommendedSelected,
            tcvn3Detected,
            header.headerRowIndex() + 1,
            header.headerRowsCount(),
            header.dataStartRowIndex() + 1,
            colInfos,
            header.fieldToCol(),
            previewRows,
            new ImportInspection.SheetStats(extracted.size(), coOwned, publicLand, warningsCount, negativeArea),
            sheetWarnings
        );

        List<Draft> drafts = extracted.stream().map(ExtractedRow::draft).toList();
        return new SheetExtraction(report, drafts, header.aiMapped());
    }

    private boolean detectTcvn3(TableSource table) {
        int hits = 0;
        int limit = Math.min(table.rows().size(), 120);
        for (int r = 0; r < limit; r++) {
            for (String val : table.rows().get(r)) {
                if (Tcvn3Converter.containsStrongMarker(val)) {
                    hits++;
                    if (hits >= 2) return true;
                }
            }
        }
        return false;
    }

    private List<List<String>> convertRows(List<List<String>> rawRows, boolean decodeTcvn3) {
        List<List<String>> out = new ArrayList<>(rawRows.size());
        for (List<String> row : rawRows) {
            List<String> converted = new ArrayList<>(row.size());
            for (String val : row) {
                converted.add(decodeTcvn3
                    ? Tcvn3Converter.toUnicode(val, true)
                    : Normalizer.normalize(val, Normalizer.Form.NFC));
            }
            out.add(converted);
        }
        return out;
    }

    private ParsedHeader analyzeHeader(List<List<String>> rows, List<CellRangeAddress> merged, String preamble, ImportOptions opts, ImportOptions.SheetConfig cfg) {
        int headerIdx = -1;
        if (cfg != null && cfg.headerRowIndex() != null && cfg.headerRowIndex() >= 1 && cfg.headerRowIndex() <= rows.size()) {
            headerIdx = cfg.headerRowIndex() - 1;
        } else {
            int scanLimit = Math.min(rows.size(), 45);
            int bestScore = -1;
            int firstNonEmpty = -1;
            for (int r = 0; r < scanLimit; r++) {
                List<String> row = rows.get(r);
                if (isBlankRow(row)) continue;
                if (firstNonEmpty < 0) firstNonEmpty = r;
                int score = scoreHeaderCandidate(row);
                if (score > bestScore) {
                    bestScore = score;
                    headerIdx = r;
                }
                if (score >= 4) break;
            }
            if (bestScore < 2 && firstNonEmpty >= 0) {
                headerIdx = firstNonEmpty;
            }
        }
        if (headerIdx < 0 || headerIdx >= rows.size()) return null;

        int maxCols = rows.get(headerIdx).size();
        int headerRowsCount = 1;
        for (int extra = 1; extra <= 2 && headerIdx + extra < rows.size(); extra++) {
            List<String> next = rows.get(headerIdx + extra);
            if (isSubHeaderRow(rows, headerIdx, headerIdx + extra, merged)) {
                headerRowsCount++;
                maxCols = Math.max(maxCols, next.size());
            } else {
                break;
            }
        }

        List<String> flattened = new ArrayList<>(maxCols);
        for (int c = 0; c < maxCols; c++) {
            flattened.add(buildFlattenedHeaderLabel(rows, headerIdx, headerRowsCount, c, merged));
        }

        int dataStart = cfg != null && cfg.dataStartRowIndex() != null && cfg.dataStartRowIndex() >= 1
            ? cfg.dataStartRowIndex() - 1
            : headerIdx + headerRowsCount;
        while (dataStart < rows.size() && (isBlankRow(rows.get(dataStart)) || isLetterGuideRow(rows.get(dataStart)))) {
            dataStart++;
        }

        Map<String, Integer> fieldToCol = resolveColumnMapping(flattened, cfg);
        String initialProfile = detectProfile(flattened, fieldToCol, preamble);
        boolean isWordParagraphTable = flattened.size() == 1 && "text".equalsIgnoreCase(flattened.getFirst());
        boolean skipAiMapping = "PROJECT_PORTFOLIO".equals(initialProfile) || "SUMMARY_ONLY".equals(initialProfile);
        boolean usedAiMapping = false;
        if (!isWordParagraphTable && !skipAiMapping && opts.aiAllowed() && gemini.isConfigured()) {
            boolean needsAiMapping = !fieldToCol.containsKey("fullName")
                || !fieldToCol.containsKey("parcelNo")
                || !fieldToCol.containsKey("mapSheet")
                || !fieldToCol.containsKey("areaM2");
            boolean hasUnmappedHeader = false;
            for (int c = 0; c < flattened.size(); c++) {
                if (!flattened.get(c).isBlank() && !fieldToCol.containsValue(c)) {
                    hasUnmappedHeader = true;
                    break;
                }
            }
            if (needsAiMapping && hasUnmappedHeader) {
                List<List<String>> samples = new ArrayList<>();
                for (int r = dataStart; r < rows.size() && samples.size() < 3; r++) {
                    if (!isBlankRow(rows.get(r)) && !isLetterGuideRow(rows.get(r))) {
                        samples.add(rows.get(r));
                    }
                }
                Map<String, Integer> aiMapped = gemini.suggestColumnMapping(flattened, samples, fieldToCol);
                for (var entry : aiMapped.entrySet()) {
                    if (cfg != null && cfg.columnMap() != null && Integer.valueOf(-1).equals(cfg.columnMap().get(entry.getKey()))) {
                        continue;
                    }
                    if (fieldToCol.putIfAbsent(entry.getKey(), entry.getValue()) == null) usedAiMapping = true;
                }
            }
        }
        List<String> mappedFields = new ArrayList<>(Collections.nCopies(maxCols, null));
        for (var entry : fieldToCol.entrySet()) {
            int col = entry.getValue();
            if (col >= 0 && col < maxCols) {
                mappedFields.set(col, entry.getKey());
            }
        }

        String profile = detectProfile(flattened, fieldToCol, preamble);
        return new ParsedHeader(headerIdx, headerRowsCount, dataStart, flattened, mappedFields, fieldToCol, profile, usedAiMapping);
    }

    private int scoreHeaderCandidate(List<String> row) {
        Set<String> concepts = new HashSet<>();
        int numericDataCells = 0;
        for (String raw : row) {
            String s = cleanHeaderKey(raw);
            if (s.isEmpty()) continue;
            if (AREA.matcher(s).matches() && s.length() < 12) numericDataCells++;
            if (s.equals("stt")) concepts.add("stt");
            else if (s.contains("thửa đất") || s.equals("số thửa") || s.equals("số thửa đất") || s.equals("thửa số") || s.contains("số hiệu thửa") || s.equals("parcelno")) concepts.add("parcel");
            else if (s.contains("tờ bản đồ") || s.equals("số tờ") || s.contains("trích đo số") || s.equals("số trích đo") || s.equals("mapsheet")) concepts.add("sheet");
            else if (s.contains("họ tên") || s.contains("họ và tên") || s.contains("chủ sử dụng") || s.equals("fullname")) concepts.add("name");
            else if (s.contains("diện tích") || s.equals("aream2")) concepts.add("area");
            else if (s.equals("loại đất") || s.equals("mục đích sử dụng") || s.equals("landuse")) concepts.add("landUse");
            else if (s.startsWith("địa chỉ") || s.equals("address") || s.equals("địa bàn") || s.equals("locality")) concepts.add("addr");
            else if (s.equals("mã người dân") || s.equals("mã hồ sơ") || s.equals("mã định danh nội bộ") || s.equals("identitykey")) concepts.add("id");
            else if (s.equals("tên dự án") || s.contains("địa điểm thực hiện dự án") || s.equals("đơn vị thực hiện") || s.contains("tổng quan về dự án")) concepts.add("portfolio");
            else if (s.equals("tổng số thửa") || s.contains("tổng số người sử dụng đất")) concepts.add("summary");
            else if (s.equals("ghi chú") || s.equals("đặc điểm")) concepts.add("note");
        }
        if (numericDataCells > 0 && concepts.size() <= 1) return 0;
        return concepts.size();
    }

    private boolean isSubHeaderRow(List<List<String>> rows, int baseHeaderIdx, int candidateIdx, List<CellRangeAddress> merged) {
        List<String> row = rows.get(candidateIdx);
        if (isBlankRow(row) || isLetterGuideRow(row)) return false;
        String first = cellAt(row, 0).strip();
        if (!first.isEmpty()) return false;

        int subLabels = 0;
        for (int c = 1; c < row.size(); c++) {
            String cell = cleanHeaderKey(row.get(c));
            if (cell.isEmpty()) continue;
            if (AREA.matcher(cell).matches()) return false;
            String parent = cleanHeaderKey(cellAt(rows.get(baseHeaderIdx), c));
            boolean underMergedParent = isMergedHorizontal(merged, baseHeaderIdx, c)
                || !parent.isEmpty()
                || cell.contains("diện tích") || cell.startsWith("dt ") || cell.startsWith("khẩu")
                || cell.contains("số hộ") || cell.startsWith("đã ") || cell.startsWith("chưa ");
            if (underMergedParent) subLabels++;
        }
        return subLabels > 0;
    }

    private boolean isMergedHorizontal(List<CellRangeAddress> merged, int row, int col) {
        for (CellRangeAddress range : merged) {
            if (row >= range.getFirstRow() && row <= range.getLastRow()
                && col >= range.getFirstColumn() && col <= range.getLastColumn()
                && range.getLastColumn() > range.getFirstColumn()) {
                return true;
            }
        }
        return false;
    }

    private String buildFlattenedHeaderLabel(List<List<String>> rows, int headerIdx, int headerRowsCount, int col, List<CellRangeAddress> merged) {
        List<String> parts = new ArrayList<>();
        for (int r = headerIdx; r < headerIdx + headerRowsCount; r++) {
            String val = cellAt(rows.get(r), col).strip();
            if (val.isEmpty()) {
                val = findMergedValue(rows, merged, r, col);
            }
            val = collapseSpaces(val);
            if (!val.isEmpty() && (parts.isEmpty() || !parts.getLast().equalsIgnoreCase(val))) {
                parts.add(val);
            }
        }
        if (parts.isEmpty()) return "";
        if (parts.size() == 1) return parts.getFirst();
        String last = parts.getLast();
        String first = parts.getFirst();
        if (cleanHeaderKey(first).startsWith("trong đó") || cleanHeaderKey(first).startsWith("số khẩu")) {
            return first + " · " + last;
        }
        return String.join(" · ", parts);
    }

    private String findMergedValue(List<List<String>> rows, List<CellRangeAddress> merged, int row, int col) {
        for (CellRangeAddress range : merged) {
            if (row >= range.getFirstRow() && row <= range.getLastRow()
                && col >= range.getFirstColumn() && col <= range.getLastColumn()) {
                return cellAt(rows.get(range.getFirstRow()), range.getFirstColumn()).strip();
            }
        }
        return "";
    }

    private boolean isLetterGuideRow(List<String> row) {
        int matches = 0, nonBlank = 0;
        for (String val : row) {
            String s = val.strip();
            if (s.isEmpty()) continue;
            nonBlank++;
            if (LETTER_GUIDE_CELL.matcher(s).matches()) matches++;
        }
        return nonBlank >= 3 && matches >= 3 && matches >= nonBlank - 1;
    }

    private Map<String, Integer> resolveColumnMapping(List<String> headers, ImportOptions.SheetConfig cfg) {
        Map<String, Integer> map = new LinkedHashMap<>();
        int areaRank = Integer.MAX_VALUE;
        Integer fallbackAreaCol = null;

        for (int c = 0; c < headers.size(); c++) {
            String label = headers.get(c);
            String norm = cleanHeaderKey(label);
            if (norm.isEmpty()) continue;

            if ("stt".equals(norm)) {
                map.putIfAbsent("stt", c);
                continue;
            }
            if ("số thửa / tờ bản đồ".equals(norm)) {
                map.putIfAbsent("parcelAndSheet", c);
                continue;
            }
            String exact = EXACT_HEADERS.get(norm);
            if (exact != null) {
                if ("areaM2".equals(exact)) {
                    int rank = norm.contains("dự kiến thu hồi") || norm.equals("aream2") ? 1 : 2;
                    if (rank < areaRank) {
                        areaRank = rank;
                        map.put("areaM2", c);
                    }
                } else {
                    map.putIfAbsent(exact, c);
                }
                continue;
            }
            if (norm.contains("tên dự án")) {
                map.putIfAbsent("_portfolioProjectName", c);
            } else if (norm.contains("địa điểm thực hiện dự án") || norm.equals("đơn vị thực hiện") || norm.contains("tổng quan về dự án")) {
                map.putIfAbsent("_portfolioMeta", c);
            } else if (norm.contains("tổng số thửa") || norm.contains("tổng số người sử dụng")) {
                map.putIfAbsent("_summaryMetric", c);
            } else if (norm.contains("có tài sản")) {
                map.putIfAbsent("hasAssetsCol", c);
            } else if (norm.contains("không có tài sản")) {
                map.putIfAbsent("noAssetsCol", c);
            } else if (norm.contains("diện tích được giao")) {
                if (3 < areaRank) {
                    areaRank = 3;
                    map.put("areaM2", c);
                }
            } else if ((norm.contains("diện tích") || norm.startsWith("dt ") || norm.contains(" dt ")) && norm.contains("còn lại")) {
                map.putIfAbsent("remainingAreaM2", c);
            } else if (norm.startsWith("tổng diện tích") || norm.equals("diện tích (m2)") || norm.equals("diện tích (m²)")) {
                if (norm.contains("quy hoạch dự án")) {
                    if (2 < areaRank) {
                        areaRank = 2;
                        map.put("areaM2", c);
                    }
                } else {
                    map.putIfAbsent("totalAreaM2", c);
                    if (fallbackAreaCol == null) fallbackAreaCol = c;
                }
            } else if (norm.contains("quy hoạch dự án") && norm.contains("diện tích")) {
                if (2 < areaRank) {
                    areaRank = 2;
                    map.put("areaM2", c);
                }
            } else if (norm.contains("diện tích") && !norm.contains("qh ") && !norm.contains("dt đất") && !norm.contains("khu xử lý") && !norm.contains("trong đó")) {
                if (fallbackAreaCol == null) fallbackAreaCol = c;
            } else if (norm.contains("số khẩu")) {
                map.putIfAbsent("_householdShares", c);
            } else if (norm.startsWith("họ") && (norm.contains("tên") || norm.contains("chủ"))) {
                map.putIfAbsent("fullName", c);
            } else if (norm.contains("thửa đất") || norm.equals("số thửa")) {
                map.putIfAbsent("parcelNo", c);
            } else if (norm.contains("tờ bản đồ") || norm.contains("trích đo")) {
                map.putIfAbsent("mapSheet", c);
            } else if (norm.startsWith("ghi chú")) {
                map.putIfAbsent("characteristics", c);
            } else if (norm.startsWith("địa chỉ")) {
                map.putIfAbsent("address", c);
            }
        }

        if (!map.containsKey("areaM2") && fallbackAreaCol != null) {
            map.put("areaM2", fallbackAreaCol);
            if (Objects.equals(map.get("totalAreaM2"), fallbackAreaCol)) {
                map.remove("totalAreaM2");
            }
        }

        if (cfg != null && cfg.columnMap() != null) {
            for (var entry : cfg.columnMap().entrySet()) {
                if (entry.getValue() == null || entry.getValue() < 0) {
                    map.remove(entry.getKey());
                } else if (entry.getValue() < headers.size()) {
                    map.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return map;
    }

    private String detectProfile(List<String> headers, Map<String, Integer> map, String preamble) {
        if (map.containsKey("_portfolioProjectName") && map.containsKey("_portfolioMeta") && !map.containsKey("parcelNo")) {
            return "PROJECT_PORTFOLIO";
        }
        if (map.containsKey("_summaryMetric") && !map.containsKey("parcelNo") && !map.containsKey("fullName")) {
            return "SUMMARY_ONLY";
        }
        String joinedHeaders = cleanHeaderKey(String.join(" ", headers));
        String normPreamble = cleanHeaderKey(preamble);
        if (map.containsKey("hasAssetsCol") || map.containsKey("noAssetsCol") || normPreamble.contains("kiểm đếm tài sản")) {
            return "ASSET_INVENTORY";
        }
        Integer nameCol = map.get("fullName");
        Integer parcelCol = map.get("parcelNo");
        if (nameCol != null && parcelCol != null && nameCol < parcelCol && (map.containsKey("mapSheet") || map.containsKey("_householdShares"))) {
            return "OWNER_SUMMARY";
        }
        if (normPreamble.contains("biên bản làm việc")) {
            return "WORKING_MINUTE";
        }
        if (parcelCol != null && (nameCol != null || map.containsKey("areaM2") || map.containsKey("totalAreaM2"))) {
            return "PARCEL_SURVEY";
        }
        if (joinedHeaders.contains("tên dự án") && joinedHeaders.contains("địa điểm")) {
            return "PROJECT_PORTFOLIO";
        }
        return "GENERIC_TABLE";
    }

    private List<ExtractedRow> extractDataRows(
            List<List<String>> rows,
            List<List<String>> locators,
            List<CellRangeAddress> merged,
            ParsedHeader header,
            String profile,
            ImportOptions opts,
            boolean decodeTcvn3) {
        List<ExtractedRow> result = new ArrayList<>();
        Map<String, Integer> colMap = header.fieldToCol();
        Integer nameColIdx = colMap.get("fullName");
        Integer parcelColIdx = colMap.get("parcelNo");
        boolean ownerSummary = "OWNER_SUMMARY".equals(profile)
            || ("ASSET_INVENTORY".equals(profile) && nameColIdx != null && parcelColIdx != null && nameColIdx < parcelColIdx);
        boolean parcelSurvey = "PARCEL_SURVEY".equals(profile) || "WORKING_MINUTE".equals(profile)
            || ("ASSET_INVENTORY".equals(profile) && (nameColIdx == null || parcelColIdx == null || parcelColIdx < nameColIdx));

        String ctxParcelNo = "", ctxMapSheet = "", ctxLocality = "", ctxAddress = "", ctxOwner = "";
        boolean pendingParcelGroupHeader = false;
        boolean inFooter = false;
        int noteEndCol = findMergedLastCol(merged, header.headerRowIndex(), colMap.get("characteristics"));

        for (int r = header.dataStartRowIndex(); r < rows.size(); r++) {
            List<String> row = rows.get(r);
            List<String> loc = r < locators.size() ? locators.get(r) : List.of();
            if (isBlankRow(row) || isLetterGuideRow(row)) continue;

            String firstNonBlank = firstNonBlank(row);
            if (FOOTER_START.matcher(firstNonBlank).matches()) {
                inFooter = true;
                continue;
            }
            if (inFooter) continue;

            String stt = colValue(row, colMap.get("stt"));
            String parcelNo = colValue(row, colMap.get("parcelNo"));
            String mapSheet = colValue(row, colMap.get("mapSheet"));
            String fullName = collapseSpaces(colValue(row, colMap.get("fullName")));
            String address = collapseSpaces(colValue(row, colMap.get("address")));
            String locality = collapseSpaces(colValue(row, colMap.get("locality")));
            String landUse = collapseSpaces(colValue(row, colMap.get("landUse")));
            String crops = collapseSpaces(colValue(row, colMap.get("crops")));
            String identityKey = colValue(row, colMap.get("identityKey"));
            String projectName = collapseSpaces(colValue(row, colMap.get("projectName")));
            String processingStatus = collapseSpaces(colValue(row, colMap.get("processingStatus")));
            String assignedEmployee = collapseSpaces(colValue(row, colMap.get("assignedEmployee")));
            String rawArea = colValue(row, colMap.get("areaM2"));
            String rawTotalArea = colValue(row, colMap.get("totalAreaM2"));
            String rawRemainingArea = colValue(row, colMap.get("remainingAreaM2"));
            String parcelAndSheet = colValue(row, colMap.get("parcelAndSheet"));

            String characteristics = readCharacteristics(row, colMap.get("characteristics"), noteEndCol);
            Integer localityFallbackCol = null;
            if (locality.isEmpty() && LOCALITY_VALUE.matcher(characteristics).matches()) {
                locality = characteristics;
                localityFallbackCol = colMap.get("characteristics");
            }
            if (locality.isEmpty()) {
                Integer addrCol = colMap.get("address");
                Integer charCol = colMap.get("characteristics");
                for (int c = 0; c < row.size(); c++) {
                    if (Objects.equals(c, nameColIdx) || Objects.equals(c, addrCol) || Objects.equals(c, charCol)) continue;
                    String mapped = c < header.mappedFields().size() ? header.mappedFields().get(c) : null;
                    if (mapped != null) continue;
                    String candidate = collapseSpaces(cellAt(row, c));
                    if (LOCALITY_VALUE.matcher(candidate).matches()) {
                        locality = candidate;
                        localityFallbackCol = c;
                        break;
                    }
                }
            }
            if ("ASSET_INVENTORY".equals(profile)) {
                crops = combineAssetInventoryStatus(crops, colValue(row, colMap.get("hasAssetsCol")), colValue(row, colMap.get("noAssetsCol")));
            }

            if (parcelNo.isEmpty() && mapSheet.isEmpty() && !parcelAndSheet.isEmpty()) {
                Matcher ps = PARCEL_AND_SHEET.matcher(parcelAndSheet);
                if (ps.matches()) {
                    parcelNo = ps.group(1).strip();
                    mapSheet = ps.group(2).strip();
                }
            }

            boolean inherited = false;
            boolean coOwned = false;
            List<String> warnings = new ArrayList<>();

            if (opts.inheritEnabled()) {
                if (ownerSummary) {
                    boolean isParcelGroupHeader = stt.isEmpty() && fullName.isEmpty() && rawArea.isEmpty() && !parcelNo.isEmpty();
                    if (isParcelGroupHeader) {
                        ctxMapSheet = mapSheet.isEmpty() ? ctxMapSheet : mapSheet;
                        ctxParcelNo = parcelNo;
                        pendingParcelGroupHeader = true;
                        continue;
                    }
                    if (!fullName.isEmpty()) {
                        ctxOwner = fullName;
                        if (!address.isEmpty()) ctxAddress = address;
                        if (!locality.isEmpty()) ctxLocality = locality;
                        boolean hadOwnParcelNo = !parcelNo.isEmpty();
                        if (parcelNo.isEmpty() && pendingParcelGroupHeader && !ctxParcelNo.isEmpty()) {
                            parcelNo = ctxParcelNo;
                            mapSheet = mapSheet.isEmpty() ? ctxMapSheet : mapSheet;
                            inherited = true;
                        } else if (mapSheet.isEmpty() && !ctxMapSheet.isEmpty() && parcelNo.equals(ctxParcelNo)) {
                            mapSheet = ctxMapSheet;
                            inherited = true;
                        }
                        if (!mapSheet.isEmpty()) ctxMapSheet = mapSheet;
                        if (hadOwnParcelNo) {
                            ctxParcelNo = parcelNo;
                            pendingParcelGroupHeader = false;
                        }
                    } else if (!parcelNo.isEmpty() || !rawArea.isEmpty() || !rawTotalArea.isEmpty()) {
                        if (!ctxOwner.isEmpty()) {
                            fullName = ctxOwner;
                            if (address.isEmpty()) address = ctxAddress;
                            if (locality.isEmpty()) locality = ctxLocality;
                            if (mapSheet.isEmpty() && !ctxMapSheet.isEmpty()) {
                                mapSheet = ctxMapSheet;
                            }
                            inherited = true;
                        }
                        pendingParcelGroupHeader = false;
                    }
                } else if (parcelSurvey) {
                    if (!parcelNo.isEmpty()) {
                        ctxParcelNo = parcelNo;
                        if (!mapSheet.isEmpty()) ctxMapSheet = mapSheet;
                        if (!locality.isEmpty()) ctxLocality = locality;
                        if (!address.isEmpty()) ctxAddress = address;

                        boolean containerLabel = fullName.isEmpty() || CO_OWNER_CONTAINER.matcher(fullName).matches();
                        if (containerLabel && hasChildOwnerRowsAhead(rows, r + 1, colMap)) {
                            continue;
                        }
                    } else if (stt.isEmpty() && !fullName.isEmpty() && !ctxParcelNo.isEmpty()) {
                        parcelNo = ctxParcelNo;
                        if (mapSheet.isEmpty()) mapSheet = ctxMapSheet;
                        if (locality.isEmpty()) locality = ctxLocality;
                        if (address.isEmpty()) address = ctxAddress;
                        inherited = true;
                        coOwned = true;
                    }
                }
            }

            if (fullName.isEmpty() && parcelNo.isEmpty() && identityKey.isEmpty() && header.labels().size() > 1) {
                continue;
            }
            if ("GENERIC_TABLE".equals(profile) && header.labels().size() == 1 && "text".equalsIgnoreCase(header.labels().getFirst())) {
                Map<String, String> raw = new LinkedHashMap<>(), src = new LinkedHashMap<>(), draft = new LinkedHashMap<>();
                String val = cellAt(row, 0);
                raw.put("column1", val);
                raw.put("column1Header", "text");
                src.put("column1", cellAt(loc, 0));
                List<String> pWarnings = new ArrayList<>();
                if (hasUnreadableText(val)) {
                    pWarnings.add("UNREADABLE");
                    draft.put("_issueDetails", "Đoạn văn bản chứa ký tự lỗi hoặc không đọc được.");
                }
                if (!pWarnings.isEmpty()) draft.put("_warnings", String.join(",", pWarnings));
                result.add(new ExtractedRow(new Draft(src, raw, draft), r + 1, pWarnings, false, false, false));
                continue;
            }

            List<String> ownerVariants = new ArrayList<>();
            if (opts.splitCoOwnersEnabled() && fullName.contains("+")) {
                for (String part : fullName.split("\\+")) {
                    String trimmed = collapseSpaces(part);
                    if (!trimmed.isEmpty()) ownerVariants.add(trimmed);
                }
                if (ownerVariants.size() > 1) coOwned = true;
            }
            if (ownerVariants.isEmpty()) ownerVariants.add(fullName);

            for (String ownerVariant : ownerVariants) {
                String ownerName = ownerVariant;
                boolean isPublic = isPublicOwner(ownerName, landUse);
                if (isPublic && "SKIP".equals(opts.effectivePublicLandPolicy())) {
                    continue;
                }
                List<String> rowWarnings = new ArrayList<>(warnings);
                if (isPublic) {
                    rowWarnings.add("PUBLIC_LAND");
                    if (ownerName.isEmpty()) {
                        ownerName = landUse.isEmpty() ? "UBND xã (đất công)" : "UBND xã (" + landUse + ")";
                    }
                }
                if (ownerVariants.size() > 1) {
                    rowWarnings.add("CO_OWNER_SPLIT");
                }
                if (inherited) {
                    rowWarnings.add("PARENT_CHILD_INHERITED");
                }
                if ("ASSET_INVENTORY".equals(profile) && !stt.isEmpty() && parcelNo.isEmpty()) {
                    rowWarnings.add("POSSIBLE_ROW_SHIFT");
                }

                List<String> issueDetails = new ArrayList<>();
                String parsedArea = parseAreaNumber(rawArea);
                if (!rawArea.isEmpty() && parsedArea.isEmpty()) {
                    parsedArea = rawArea;
                    String code = hasUnreadableText(rawArea) ? "UNREADABLE" : "INVALID_FORMAT";
                    rowWarnings.add(code);
                    issueDetails.add("Sai định dạng Diện tích thu hồi: \"" + rawArea + "\"");
                }
                String parsedTotalArea = parseAreaNumber(rawTotalArea);
                if (!rawTotalArea.isEmpty() && parsedTotalArea.isEmpty()) {
                    parsedTotalArea = rawTotalArea;
                    rowWarnings.add(hasUnreadableText(rawTotalArea) ? "UNREADABLE" : "INVALID_FORMAT");
                    issueDetails.add("Sai định dạng Tổng diện tích: \"" + rawTotalArea + "\"");
                }
                String parsedRemaining = parseAreaNumber(rawRemainingArea);
                if (!rawRemainingArea.isEmpty() && parsedRemaining.isEmpty()) {
                    parsedRemaining = rawRemainingArea;
                    rowWarnings.add(hasUnreadableText(rawRemainingArea) ? "UNREADABLE" : "INVALID_FORMAT");
                    issueDetails.add("Sai định dạng Diện tích còn lại: \"" + rawRemainingArea + "\"");
                }
                if (isNegativeNumber(parsedArea) || isNegativeNumber(parsedRemaining)) {
                    rowWarnings.add("NEGATIVE_AREA");
                }
                if (exceedsTotal(parsedArea, parsedTotalArea)) {
                    rowWarnings.add("AREA_EXCEEDS_TOTAL");
                }

                Map<String, String> raw = new LinkedHashMap<>();
                Map<String, String> src = new LinkedHashMap<>();
                Map<String, String> draft = new LinkedHashMap<>();

                int colLimit = Math.max(row.size(), header.labels().size());
                for (int c = 0; c < colLimit; c++) {
                    String cellVal = cellAt(row, c);
                    if (cellVal.length() > 8192) throw error(422, "Ô dữ liệu quá dài");
                    String key = "column" + (c + 1);
                    raw.put(key, cellVal);
                    raw.put(key + "Header", c < header.labels().size() ? header.labels().get(c) : "");
                    src.put(key, c < loc.size() ? loc.get(c) : "");
                    if (!cellVal.isBlank() && (hasUnreadableText(cellVal) || (!decodeTcvn3 && Tcvn3Converter.containsStrongMarker(cellVal)))) {
                        rowWarnings.add("UNREADABLE");
                        String colLabel = c < header.labels().size() && !header.labels().get(c).isBlank() ? header.labels().get(c) : key;
                        issueDetails.add("Không đọc được tại cột [" + colLabel + "]: \"" + cellVal + "\"");
                    }
                }

                if (!isPublic && colMap.containsKey("fullName") && ownerName.isEmpty()) {
                    rowWarnings.add("NOT_FOUND");
                    issueDetails.add("Không tìm thấy Họ và tên");
                }
                if ((colMap.containsKey("parcelNo") || colMap.containsKey("parcelAndSheet")) && parcelNo.isEmpty()) {
                    rowWarnings.add("NOT_FOUND");
                    issueDetails.add("Không tìm thấy Số thửa");
                }
                if ((colMap.containsKey("mapSheet") || colMap.containsKey("parcelAndSheet")) && mapSheet.isEmpty()) {
                    rowWarnings.add("NOT_FOUND");
                    issueDetails.add("Không tìm thấy Tờ bản đồ");
                }
                if (colMap.containsKey("areaM2") && rawArea.isEmpty()) {
                    rowWarnings.add("NOT_FOUND");
                    issueDetails.add("Không tìm thấy Diện tích thu hồi");
                }

                putIfNonBlank(draft, src, "identityKey", identityKey, loc, colMap.get("identityKey"));
                putIfNonBlank(draft, src, "fullName", ownerName, loc, colMap.get("fullName"));
                putIfNonBlank(draft, src, "address", address, loc, colMap.get("address"));
                putIfNonBlank(draft, src, "locality", locality, loc, colMap.get("locality") != null ? colMap.get("locality") : localityFallbackCol);
                putIfNonBlank(draft, src, "parcelNo", parcelNo, loc, colMap.get("parcelNo"));
                putIfNonBlank(draft, src, "mapSheet", mapSheet, loc, colMap.get("mapSheet"));
                putIfNonBlank(draft, src, "areaM2", parsedArea, loc, colMap.get("areaM2"));
                putIfNonBlank(draft, src, "totalAreaM2", parsedTotalArea, loc, colMap.get("totalAreaM2"));
                putIfNonBlank(draft, src, "remainingAreaM2", parsedRemaining, loc, colMap.get("remainingAreaM2"));
                putIfNonBlank(draft, src, "landUse", landUse, loc, colMap.get("landUse"));
                putIfNonBlank(draft, src, "crops", crops, loc, colMap.get("crops"));
                putIfNonBlank(draft, src, "characteristics", characteristics, loc, colMap.get("characteristics"));
                putIfNonBlank(draft, src, "projectName", projectName, loc, colMap.get("projectName"));
                putIfNonBlank(draft, src, "processingStatus", processingStatus, loc, colMap.get("processingStatus"));
                putIfNonBlank(draft, src, "assignedEmployee", assignedEmployee, loc, colMap.get("assignedEmployee"));

                if (!draft.containsKey("parcelNo") && !parcelNo.isEmpty()) {
                    draft.put("parcelNo", parcelNo);
                    src.put("parcelNo", firstLocator(loc, colMap.get("parcelAndSheet"), colMap.get("parcelNo")));
                }
                if (!draft.containsKey("mapSheet") && !mapSheet.isEmpty()) {
                    draft.put("mapSheet", mapSheet);
                    src.put("mapSheet", firstLocator(loc, colMap.get("parcelAndSheet"), colMap.get("mapSheet")));
                }
                if (!draft.containsKey("address") && !ownerName.isEmpty()) {
                    Matcher tdp = TDP_SUFFIX.matcher(ownerName);
                    if (tdp.find()) {
                        draft.put("address", tdp.group(1).strip());
                        src.put("address", src.getOrDefault("fullName", firstLocator(loc, 0)));
                    }
                }
                if (!draft.containsKey("locality") && !locality.isEmpty()) {
                    draft.put("locality", locality);
                    src.put("locality", firstLocator(loc, localityFallbackCol, colMap.get("characteristics"), 0));
                }
                if (isPublic) draft.put("_publicLand", "true");
                List<String> uniqueWarnings = new ArrayList<>(new LinkedHashSet<>(rowWarnings));
                if (!uniqueWarnings.isEmpty()) draft.put("_warnings", String.join(",", uniqueWarnings));
                if (!issueDetails.isEmpty()) draft.put("_issueDetails", String.join(" | ", new LinkedHashSet<>(issueDetails)));

                result.add(new ExtractedRow(new Draft(src, raw, draft), r + 1, uniqueWarnings, isPublic, inherited, coOwned));
            }
        }
        return result;
    }

    private int findMergedLastCol(List<CellRangeAddress> merged, int headerRow, Integer col) {
        if (col == null) return -1;
        int last = col;
        for (CellRangeAddress range : merged) {
            if (headerRow >= range.getFirstRow() && headerRow <= range.getLastRow()
                && col >= range.getFirstColumn() && col <= range.getLastColumn()) {
                last = Math.max(last, range.getLastColumn());
            }
        }
        return last;
    }

    private String readCharacteristics(List<String> row, Integer noteCol, int noteEndCol) {
        if (noteCol == null) return "";
        String direct = collapseSpaces(cellAt(row, noteCol));
        if (!direct.isEmpty()) return direct;
        if (noteEndCol > noteCol) {
            for (int c = noteCol + 1; c <= noteEndCol; c++) {
                String v = collapseSpaces(cellAt(row, c));
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    private String combineAssetInventoryStatus(String crops, String hasAssets, String noAssets) {
        List<String> parts = new ArrayList<>();
        if (!crops.isEmpty()) parts.add(crops);
        if (!hasAssets.isEmpty()) parts.add("Có tài sản/cây cối: " + hasAssets);
        if (!noAssets.isEmpty()) parts.add("Không có tài sản: " + noAssets);
        return String.join(" · ", parts);
    }

    private boolean hasChildOwnerRowsAhead(List<List<String>> rows, int nextIdx, Map<String, Integer> colMap) {
        for (int i = nextIdx; i < rows.size(); i++) {
            List<String> next = rows.get(i);
            if (isBlankRow(next) || isLetterGuideRow(next)) continue;
            if (FOOTER_START.matcher(firstNonBlank(next)).matches()) return false;
            String stt = colValue(next, colMap.get("stt"));
            String parcel = colValue(next, colMap.get("parcelNo"));
            String name = colValue(next, colMap.get("fullName"));
            return stt.isEmpty() && parcel.isEmpty() && !name.isEmpty();
        }
        return false;
    }

    private boolean isPublicOwner(String ownerName, String landUse) {
        if (PUBLIC_OWNER.matcher(ownerName).matches()) return true;
        if (ownerName.isEmpty()) {
            String lu = landUse.toUpperCase(Locale.ROOT);
            return lu.equals("DGT") || lu.equals("DTL") || lu.equals("DRA") || lu.equals("BCS") || lu.equals("SON");
        }
        return false;
    }

    private String parseAreaNumber(String value) {
        if (value == null || value.isBlank()) return "";
        Matcher area = AREA.matcher(value.strip());
        if (!area.matches()) return "";
        String num = area.group(1);
        return num.contains(",")
            ? num.replace(".", "").replace(',', '.')
            : num.matches("-?\\d{1,3}(\\.\\d{3})+") ? num.replace(".", "") : num;
    }

    private boolean isNegativeNumber(String numericStr) {
        if (numericStr == null || numericStr.isEmpty()) return false;
        try {
            return new BigDecimal(numericStr).signum() < 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean exceedsTotal(String area, String total) {
        if (area.isEmpty() || total.isEmpty()) return false;
        try {
            BigDecimal a = new BigDecimal(area);
            BigDecimal t = new BigDecimal(total);
            return a.subtract(t).compareTo(new BigDecimal("0.05")) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void putIfNonBlank(Map<String, String> draft, Map<String, String> src, String key, String value, List<String> loc, Integer col) {
        if (value == null || value.isBlank()) return;
        draft.put(key, value);
        src.put(key, firstLocator(loc, col));
    }

    private String firstLocator(List<String> loc, Integer... cols) {
        for (Integer col : cols) {
            if (col != null && col >= 0 && col < loc.size() && !loc.get(col).isBlank()) {
                return loc.get(col);
            }
        }
        return loc.isEmpty() ? "row" : loc.stream().filter(s -> !s.isBlank()).findFirst().orElse("row");
    }

    private String colValue(List<String> row, Integer col) {
        return col == null ? "" : cellAt(row, col).strip();
    }

    private String cellAt(List<String> row, int col) {
        return col >= 0 && col < row.size() && row.get(col) != null ? row.get(col) : "";
    }

    private String firstNonBlank(List<String> row) {
        for (String val : row) {
            if (val != null && !val.isBlank()) return val.strip();
        }
        return "";
    }

    private boolean isBlankRow(List<String> row) {
        for (String val : row) {
            if (val != null && !val.isBlank()) return false;
        }
        return true;
    }

    private String collapseSpaces(String text) {
        return text == null ? "" : text.replace('\u00A0', ' ').replaceAll("\\s+", " ").strip();
    }

    private String cleanHeaderKey(String text) {
        return collapseSpaces(Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFC)).toLowerCase(Locale.ROOT);
    }

    private boolean hasUnreadableText(String text) {
        if (text == null || text.isBlank()) return false;
        String trimmed = text.strip();
        if (EXCEL_ERROR_TEXT.matcher(trimmed).matches()) return true;
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch == '\uFFFD') return true;
            if (Character.isISOControl(ch) && ch != '\n' && ch != '\r' && ch != '\t') return true;
        }
        return false;
    }

    private List<ExtractedRow> enrichWithGemini(
            List<ExtractedRow> extracted,
            String tableName,
            ParsedHeader header,
            ImportOptions opts,
            boolean previewMode) {
        boolean isWordParagraphs = "GENERIC_TABLE".equals(header.profile())
            && header.labels().size() == 1
            && "text".equalsIgnoreCase(header.labels().getFirst());

        // Strict privacy guard: never call external AI unless allowed by options
        if (!opts.aiAllowed()) {
            if (!isWordParagraphs) return extracted;
            List<ExtractedRow> manualOnly = new ArrayList<>(extracted.size());
            for (ExtractedRow er : extracted) {
                Map<String, String> nextValues = new LinkedHashMap<>(er.draft().values());
                LinkedHashSet<String> warns = new LinkedHashSet<>(er.warnings());
                warns.add("NOT_FOUND");
                nextValues.put("_warnings", String.join(",", warns));
                String prev = nextValues.getOrDefault("_issueDetails", "");
                String note = "Văn bản Word dạng đoạn văn chưa có bảng — vui lòng kiểm tra và điền các trường bắt buộc từ dữ liệu gốc.";
                nextValues.put("_issueDetails", prev.isBlank() ? note : prev + " | " + note);
                manualOnly.add(new ExtractedRow(
                    new Draft(er.draft().source(), er.draft().raw(), nextValues),
                    er.rowNumber(),
                    new ArrayList<>(warns),
                    er.publicLand(),
                    er.inherited(),
                    er.coOwned()
                ));
            }
            return manualOnly;
        }

        boolean isWordTable = tableName != null && (tableName.startsWith("Bảng ") || "Văn bản Word".equals(tableName));

        List<GeminiFieldParser.SourceRowInput> aiInputs = new ArrayList<>();
        int scanLimit = previewMode ? Math.min(10, extracted.size()) : extracted.size();

        for (int i = 0; i < scanLimit; i++) {
            ExtractedRow er = extracted.get(i);
            Map<String, String> draft = er.draft().values();
            Map<String, String> raw = er.draft().raw();

            if (isWordParagraphs) {
                String text = raw.getOrDefault("column1", "");
                if (!text.isBlank()) {
                    aiInputs.add(new GeminiFieldParser.SourceRowInput(
                        i,
                        "WORD_PARAGRAPH",
                        Map.of("text", text),
                        Normalizer.normalize(text, Normalizer.Form.NFC),
                        Map.of()
                    ));
                }
                continue;
            }

            if (!gemini.isConfigured()) continue;

            boolean hasMissingCore = isBlank(draft.get("fullName"))
                || isBlank(draft.get("parcelNo"))
                || isBlank(draft.get("mapSheet"))
                || isBlank(draft.get("areaM2"));
            boolean hasUnmappedContent = false;
            for (int c = 0; c < header.labels().size(); c++) {
                String mapped = c < header.mappedFields().size() ? header.mappedFields().get(c) : null;
                if (mapped == null && !isBlank(raw.get("column" + (c + 1)))) {
                    hasUnmappedContent = true;
                    break;
                }
            }
            boolean hasStrictWarning = er.warnings().stream().anyMatch(w ->
                "NOT_FOUND".equals(w) || "INVALID_FORMAT".equals(w) || "POSSIBLE_ROW_SHIFT".equals(w));

            if (hasMissingCore || hasUnmappedContent || hasStrictWarning) {
                Map<String, String> cells = new LinkedHashMap<>();
                StringBuilder fullText = new StringBuilder();
                for (int c = 1; ; c++) {
                    String key = "column" + c;
                    if (!raw.containsKey(key)) break;
                    String val = raw.getOrDefault(key, "");
                    String hdr = raw.getOrDefault(key + "Header", "");
                    String label = hdr.isBlank() ? key : hdr;
                    if (!val.isBlank()) {
                        cells.put(label, val);
                        if (!fullText.isEmpty()) fullText.append(" | ");
                        fullText.append(val);
                    }
                }
                Map<String, String> alreadyMapped = new LinkedHashMap<>();
                for (String k : GeminiFieldParser.ALLOWED_FIELDS) {
                    String v = draft.get(k);
                    if (!isBlank(v)) alreadyMapped.put(k, v);
                }
                aiInputs.add(new GeminiFieldParser.SourceRowInput(
                    i,
                    isWordTable ? "WORD_TABLE_ROW" : "EXCEL_ROW",
                    cells,
                    Normalizer.normalize(fullText.toString(), Normalizer.Form.NFC),
                    alreadyMapped
                ));
            }
        }

        if (aiInputs.isEmpty()) return extracted;

        Map<Integer, GeminiFieldParser.ParsedRowResult> parsedByIdx = gemini.extractAndVerifyRows(aiInputs);
        List<ExtractedRow> out = new ArrayList<>(extracted.size());

        for (int i = 0; i < extracted.size(); i++) {
            ExtractedRow er = extracted.get(i);
            GeminiFieldParser.ParsedRowResult ai = parsedByIdx.get(i);
            if (ai == null) {
                out.add(er);
                continue;
            }
            if (isWordParagraphs && !ai.isDataRow() && ai.warnings().isEmpty()) {
                continue;
            }

            Map<String, String> nextValues = new LinkedHashMap<>(er.draft().values());
            Map<String, String> nextSource = new LinkedHashMap<>(er.draft().source());
            String fallbackLoc = nextSource.getOrDefault("column1", nextSource.values().stream().findFirst().orElse("row"));
            boolean enrichedAnyField = false;

            for (var entry : ai.verbatimValues().entrySet()) {
                String k = entry.getKey();
                String v = entry.getValue();
                if (!isBlank(v) && isBlank(nextValues.get(k))) {
                    nextValues.put(k, v);
                    nextSource.putIfAbsent(k, fallbackLoc);
                    enrichedAnyField = true;
                }
            }

            LinkedHashSet<String> mergedWarnings = new LinkedHashSet<>(er.warnings());
            mergedWarnings.remove("NOT_FOUND");
            mergedWarnings.addAll(ai.warnings());

            LinkedHashSet<String> mergedDetails = new LinkedHashSet<>();
            String prevDetails = nextValues.get("_issueDetails");
            if (!isBlank(prevDetails)) {
                for (String part : prevDetails.split("\\s*\\|\\s*")) {
                    if (part.isBlank()) continue;
                    boolean resolvedNotFound = false;
                    for (var fl : GeminiFieldParser.FIELD_LABELS.entrySet()) {
                        if (part.equals("Không tìm thấy " + fl.getValue()) && !isBlank(nextValues.get(fl.getKey()))) {
                            resolvedNotFound = true;
                            break;
                        }
                    }
                    if (!resolvedNotFound) mergedDetails.add(part);
                }
            }
            mergedDetails.addAll(ai.issueDetails());

            if (!isWordParagraphs) {
                for (String core : GeminiFieldParser.CORE_DATA_FIELDS) {
                    if (isBlank(nextValues.get(core)) && header.fieldToCol().containsKey(core)) {
                        if ("fullName".equals(core) && er.publicLand()) continue;
                        mergedWarnings.add("NOT_FOUND");
                        mergedDetails.add("Không tìm thấy " + GeminiFieldParser.FIELD_LABELS.getOrDefault(core, core));
                    }
                }
            }

            if (mergedWarnings.isEmpty()) {
                nextValues.remove("_warnings");
            } else {
                nextValues.put("_warnings", String.join(",", mergedWarnings));
            }
            if (mergedDetails.isEmpty()) {
                nextValues.remove("_issueDetails");
            } else {
                nextValues.put("_issueDetails", String.join(" | ", mergedDetails));
            }
            if (gemini.isConfigured() && enrichedAnyField) {
                nextValues.put("_aiParsed", "true");
            }

            out.add(new ExtractedRow(
                new Draft(nextSource, er.draft().raw(), nextValues),
                er.rowNumber(),
                new ArrayList<>(mergedWarnings),
                er.publicLand(),
                er.inherited(),
                er.coOwned()
            ));
        }
        return out;
    }

    private boolean isBlank(String val) {
        return val == null || val.isBlank();
    }

    private String profileLabel(String profile) {
        return switch (profile) {
            case "PARCEL_SURVEY" -> "Bảng thống kê thửa đất theo hiện trạng / trích đo";
            case "OWNER_SUMMARY" -> "Bảng tổng hợp theo chủ sử dụng (nhiều thửa)";
            case "ASSET_INVENTORY" -> "Danh sách kiểm đếm tài sản, cây cối hoa màu";
            case "WORKING_MINUTE" -> "Biên bản làm việc / rà soát quy chủ";
            case "PROJECT_PORTFOLIO" -> "Danh mục dự án GPMB (bỏ qua khi nhập người dân)";
            case "SUMMARY_ONLY" -> "Bảng tổng hợp số liệu (không có từng hộ)";
            default -> "Bảng dữ liệu chung";
        };
    }
}
