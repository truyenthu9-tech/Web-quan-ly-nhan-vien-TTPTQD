package vn.ptqd.drs;

import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

class OfficeReaderTest {
    @TempDir Path directory;
    final OfficeReader office=new OfficeReader();

    @Test void mapsVietnameseSpreadsheetHeadingsAndKeepsSource() throws Exception {
        Path file=directory.resolve("sample.xlsx");
        try(var book=new XSSFWorkbook(); OutputStream out=Files.newOutputStream(file)){
            var sheet=book.createSheet("Mẫu");
            var header=sheet.createRow(0);
            header.createCell(0).setCellValue("Mã người dân");
            header.createCell(1).setCellValue("Họ và tên");
            var row=sheet.createRow(1);
            row.createCell(0).setCellValue("P-01");
            row.createCell(1).setCellValue("Hồ sơ thử nghiệm");
            book.write(out);
        }
        var rows=office.read(file,"sample.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values()).containsEntry("identityKey","P-01").containsEntry("fullName","Hồ sơ thử nghiệm");
        assertThat(rows.getFirst().source().get("identityKey")).endsWith("A2");
    }

    @Test void mapsFullNameAddressAndAssignedEmployeeColumns() throws Exception {
        Path file=directory.resolve("assignee.xlsx");
        try(var book=new XSSFWorkbook(); OutputStream out=Files.newOutputStream(file)){
            var sheet=book.createSheet("DanhSach");
            var header=sheet.createRow(0);
            header.createCell(0).setCellValue("Họ và tên");
            header.createCell(1).setCellValue("Địa chỉ");
            header.createCell(2).setCellValue("Nhân viên phụ trách");
            var row=sheet.createRow(1);
            row.createCell(0).setCellValue("Nguyễn Văn A");
            row.createCell(1).setCellValue("Số 12 Đường Lê Lợi");
            row.createCell(2).setCellValue("Trần Thị B");
            book.write(out);
        }
        var rows=office.read(file,"assignee.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values())
            .containsEntry("fullName","Nguyễn Văn A")
            .containsEntry("address","Số 12 Đường Lê Lợi")
            .containsEntry("assignedEmployee","Trần Thị B");
    }

    @Test void readsGeneratedTayTuuSampleFixtures() throws Exception {
        for (String name : java.util.List.of(
                "tay-tuu-du-an-1-cong-vien-cong-nghe-so.xlsx",
                "tay-tuu-du-an-2-tai-dinh-cu-1-5ha.xlsx",
                "tay-tuu-du-an-3-vanh-dai-3-5.xlsx")) {
            Path p = Path.of("tests/fixtures/" + name);
            if (!Files.exists(p)) p = Path.of("../../tests/fixtures/" + name);
            assertThat(Files.exists(p)).isTrue();
            var rows = office.read(p, name);
            assertThat(rows).isNotEmpty();
            assertThat(rows.getFirst().values()).containsKeys("identityKey", "fullName", "address", "assignedEmployee", "locality", "mapSheet", "parcelNo", "areaM2");
        }
    }

    @Test void mapsFakeLandRecoveryLayoutAllSevenColumns() throws Exception {
        Path file = directory.resolve("du_lieu_gia_thu_hoi_dat_tay_tuu.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("Du lieu gia");
            var header = sheet.createRow(0);
            String[] cols = {"Mã hồ sơ", "Họ tên chủ sử dụng đất", "Dự án thực hiện", "Số thửa / Tờ bản đồ", "Diện tích dự kiến thu hồi", "Văn bản / Nguồn công khai", "Trạng thái xử lý"};
            for (int i = 0; i < cols.length; i++) header.createCell(i).setCellValue(cols[i]);
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("HGD001");
            row.createCell(1).setCellValue("Hộ gia đình ông Đinh Đức Cường (TDP Tây Tựu 6)");
            row.createCell(2).setCellValue("Hạ tầng kỹ thuật khu đất phục vụ tái định cư (giả lập C)");
            row.createCell(3).setCellValue("Thửa 294, tờ bản đồ 40");
            row.createCell(4).setCellValue("684,5 m²");
            row.createCell(5).setCellValue("Thông báo thu hồi đất số 001/TB-UBND ngày 25/10/2026 (dữ liệu giả)");
            row.createCell(6).setCellValue("Đã chi trả bồi thường");
            var row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("HGD012");
            row2.createCell(1).setCellValue("Hộ gia đình bà Phạm Thu Oanh");
            row2.createCell(2).setCellValue("Xây dựng đường Vành đai 3,5 (đoạn giả lập B)");
            row2.createCell(3).setCellValue("Thửa 193 & 8, tờ bản đồ 56");
            row2.createCell(4).setCellValue("533 m² (gồm 423 m² và 110 m²)");
            row2.createCell(5).setCellValue("Thông báo thu hồi đất số 012/TB-UBND ngày 04/09/2026 (dữ liệu giả)");
            row2.createCell(6).setCellValue("Chưa kiểm đếm");
            book.write(out);
        }
        var rows = office.read(file, "du_lieu_gia_thu_hoi_dat_tay_tuu.xlsx");
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().values())
            .containsEntry("identityKey", "HGD001")
            .containsEntry("fullName", "Hộ gia đình ông Đinh Đức Cường (TDP Tây Tựu 6)")
            .containsEntry("address", "TDP Tây Tựu 6")
            .containsEntry("projectName", "Hạ tầng kỹ thuật khu đất phục vụ tái định cư (giả lập C)")
            .containsEntry("parcelNo", "294")
            .containsEntry("mapSheet", "40")
            .containsEntry("areaM2", "684.5")
            .containsEntry("characteristics", "Thông báo thu hồi đất số 001/TB-UBND ngày 25/10/2026 (dữ liệu giả)")
            .containsEntry("processingStatus", "Đã chi trả bồi thường");
        assertThat(rows.get(1).values())
            .containsEntry("identityKey", "HGD012")
            .containsEntry("parcelNo", "193 & 8")
            .containsEntry("mapSheet", "56")
            .containsEntry("areaM2", "533");
    }

    @Test void mapsWordTableWithoutTurningItsHeadingIntoAnImportRow() throws Exception {
        Path file=directory.resolve("sample.docx");
        try(var doc=new XWPFDocument(); OutputStream out=Files.newOutputStream(file)){
            doc.createParagraph().createRun().setText("Danh sách hồ sơ");
            var table=doc.createTable(2,2);
            table.getRow(0).getCell(0).setText("Địa bàn");
            table.getRow(0).getCell(1).setText("Số thửa");
            table.getRow(1).getCell(0).setText("Mẫu B");
            table.getRow(1).getCell(1).setText("004");
            doc.write(out);
        }
        var rows=office.read(file,"sample.docx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values()).containsEntry("locality","Mẫu B").containsEntry("parcelNo","004");
    }

    @Test void rejectsMismatchedContent() throws Exception {
        var file=Files.writeString(directory.resolve("fake.xlsx"),"not an Office file");
        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(()->office.check(file,"fake.xlsx"))
            .satisfies(error->assertThat(error.getStatusCode().value()).isEqualTo(415));
    }

    @Test void decodesTcvn3AndMixedUnicodeTokensAccurately() throws Exception {
        Path file = directory.resolve("tcvn3-mixed.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("VanLangGiaLap");
            var h = sheet.createRow(0);
            String[] cols = {"STT", "thöa ®Êt sè", "Tê b¶n ®å", "DiÖn tÝch (m2)", "Lo¹i ®Êt", "§Þa chØ", "Hä tªn chñ sö dông", "DiÖn tÝch quy ho¹ch dù ¸n (m2)", "Ghi chó"};
            for (int i = 0; i < cols.length; i++) h.createCell(i).setCellValue(cols[i]);

            var r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue(1);
            r1.createCell(1).setCellValue(18);
            r1.createCell(2).setCellValue(120);
            r1.createCell(3).setCellValue(250);
            r1.createCell(4).setCellValue("LUC");
            r1.createCell(5).setCellValue("Th«n MÉu A");
            r1.createCell(6).setCellValue("Đỗ Văn Mẫu (®· chÕt), sö dông con: §ç ThÞ Thö");
            r1.createCell(7).setCellValue(116);
            r1.createCell(8).setCellValue("MÉu kiÓm tra");

            var r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue(2);
            r2.createCell(1).setCellValue(19);
            r2.createCell(2).setCellValue(120);
            r2.createCell(3).setCellValue(300);
            r2.createCell(4).setCellValue("LUC");
            r2.createCell(5).setCellValue("VÜnh MÉu");
            r2.createCell(6).setCellValue("Lộ Thị Mẫu");
            r2.createCell(7).setCellValue(200);

            var r3 = sheet.createRow(3);
            r3.createCell(0).setCellValue(3);
            r3.createCell(1).setCellValue(20);
            r3.createCell(2).setCellValue(120);
            r3.createCell(3).setCellValue(400);
            r3.createCell(4).setCellValue("LUC");
            r3.createCell(5).setCellValue("Mü MÉu");
            r3.createCell(6).setCellValue("Vũ Văn TØnh (®· chÕt), NguyÔn ThÞ Dịu");
            r3.createCell(7).setCellValue(400);
            book.write(out);
        }
        var inspection = office.inspect(file, "tcvn3-mixed.xlsx", ImportOptions.defaults());
        assertThat(inspection.sheets()).hasSize(1);
        assertThat(inspection.sheets().getFirst().tcvn3Detected()).isTrue();

        var rows = office.read(file, "tcvn3-mixed.xlsx");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).values())
            .containsEntry("fullName", "Đỗ Văn Mẫu (đã chết), sử dụng con: Đỗ Thị Thử")
            .containsEntry("address", "Thôn Mẫu A")
            .containsEntry("parcelNo", "18")
            .containsEntry("mapSheet", "120")
            .containsEntry("areaM2", "116")
            .containsEntry("totalAreaM2", "250")
            .containsEntry("characteristics", "Mẫu kiểm tra");
        assertThat(rows.get(1).values())
            .containsEntry("fullName", "Lộ Thị Mẫu")
            .containsEntry("address", "Vĩnh Mẫu");
        assertThat(rows.get(2).values())
            .containsEntry("fullName", "Vũ Văn Tỉnh (đã chết), Nguyễn Thị Dịu")
            .containsEntry("address", "Mỹ Mẫu");
    }

    @Test void readsMultiRowHeadersCoOwnedParentChildFloatCleanupAndSkipsFooter() throws Exception {
        Path file = directory.resolve("dong-tu-style.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("Hiện trạng");
            sheet.createRow(0).createCell(0).setCellValue("BẢNG THỐNG KÊ THỬA ĐẤT GIẢ LẬP");
            sheet.createRow(1).createCell(0).setCellValue("Dự án: Dự án giả lập A");
            var sum = sheet.createRow(2);
            sum.createCell(0).setCellValue("Tổng diện tích quy hoạch dự án:");
            sum.createCell(4).setCellValue(1000.5);

            var h1 = sheet.createRow(4);
            String[] h1Cols = {"STT", "Thửa đất số", "Trích đo số", "Tổng diện tích (m2)", "Loại đất", "Họ và tên người sử dụng đất", "Tổng diện tích quy hoạch dự án (m2)", "Trong đó", "", "Diện tích còn lại (m2)", "Ghi chú", ""};
            for (int i = 0; i < h1Cols.length; i++) h1.createCell(i).setCellValue(h1Cols[i]);
            var h2 = sheet.createRow(5);
            h2.createCell(7).setCellValue("Diện tích QH giao thông(m2)");
            h2.createCell(8).setCellValue("Diện tích QH cây xanh(m2)");
            sheet.addMergedRegion(new CellRangeAddress(4, 4, 7, 8));
            sheet.addMergedRegion(new CellRangeAddress(4, 5, 10, 11));

            var guide = sheet.createRow(6);
            String[] letters = {"A", "B", "C", "C=G+J", "E", "F", "G=H+I", "H", "I", "J", "K"};
            for (int i = 0; i < letters.length; i++) guide.createCell(i).setCellValue(letters[i]);

            // Parent co-owned row
            var p = sheet.createRow(7);
            p.createCell(0).setCellValue(1);
            p.createCell(1).setCellValue(1);
            p.createCell(2).setCellValue("01");
            p.createCell(3).setCellValue(775.2);
            p.createCell(4).setCellValue("LUC");
            p.createCell(5).setCellValue("Đồng sử dụng");
            p.createCell(6).setCellValue(71.2);
            p.createCell(9).setCellValue(704);
            p.createCell(11).setCellValue("Thôn Mẫu 1");

            // Child 1
            var c1 = sheet.createRow(8);
            c1.createCell(3).setCellValue(767);
            c1.createCell(4).setCellValue("LUC");
            c1.createCell(5).setCellValue("Nguyễn Văn Mẫu 1");
            c1.createCell(6).setCellValue(71.2);
            c1.createCell(9).setCellValue(695.8);
            c1.createCell(11).setCellValue("Thôn Mẫu 1");

            // Child 2 (UBND xã with float noise)
            var c2 = sheet.createRow(9);
            c2.createCell(3).setCellValue(8.2000000000000455);
            c2.createCell(4).setCellValue("LUC");
            c2.createCell(5).setCellValue("UBND xã");
            c2.createCell(6).setCellValue(-2.3092638912203256e-14);
            c2.createCell(9).setCellValue(8.2000000000000455);
            c2.createCell(11).setCellValue("Thôn Mẫu 1");

            // Single owner with float noise
            var s = sheet.createRow(10);
            s.createCell(0).setCellValue(2);
            s.createCell(1).setCellValue(3);
            s.createCell(2).setCellValue("01");
            s.createCell(3).setCellValue(293);
            s.createCell(4).setCellValue("LUC");
            s.createCell(5).setCellValue("Trần Văn Mẫu 2");
            s.createCell(6).setCellValue(251.3);
            s.createCell(9).setCellValue(41.699999999999989);
            s.createCell(11).setCellValue("Thôn Mẫu 1");

            // Footer + signatures
            var tot = sheet.createRow(11);
            tot.createCell(0).setCellValue("Tổng");
            tot.createCell(3).setCellValue(1068.2);
            sheet.createRow(12).createCell(0).setCellValue("Người lập");
            sheet.createRow(13).createCell(0).setCellValue("Nguyễn Ký Tên");
            book.write(out);
        }

        var rows = office.read(file, "dong-tu-style.xlsx");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).values())
            .containsEntry("fullName", "Nguyễn Văn Mẫu 1")
            .containsEntry("parcelNo", "1")
            .containsEntry("mapSheet", "01")
            .containsEntry("areaM2", "71.2")
            .containsEntry("locality", "Thôn Mẫu 1");
        assertThat(rows.get(1).values())
            .containsEntry("fullName", "UBND xã")
            .containsEntry("parcelNo", "1")
            .containsEntry("mapSheet", "01")
            .containsEntry("areaM2", "0")
            .containsEntry("_publicLand", "true");
        assertThat(rows.get(2).values())
            .containsEntry("fullName", "Trần Văn Mẫu 2")
            .containsEntry("parcelNo", "3")
            .containsEntry("remainingAreaM2", "41.7");
    }

    @Test void readsOwnerSummaryWithMultipleParcelsAndNegativeWarning() throws Exception {
        Path file = directory.resolve("theo-chu.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("TheoChu");
            var h = sheet.createRow(0);
            String[] cols = {"STT", "Họ tên chủ sử dụng", "Tờ bản đồ", "thửa đất số", "Tổng diện tích (m2)", "Diện tích quy hoạch dự án (m2)", "DT đất còn lại (m2)", "Ghi chú"};
            for (int i = 0; i < cols.length; i++) h.createCell(i).setCellValue(cols[i]);

            // Stray parcel header row before owner
            var ph = sheet.createRow(1);
            ph.createCell(2).setCellValue(120);
            ph.createCell(3).setCellValue(754);
            ph.createCell(4).setCellValue(617.8);

            // Owner row (inherits missing mapSheet 120 from header row? Wait: parcel matches 754)
            var r1 = sheet.createRow(2);
            r1.createCell(0).setCellValue(1);
            r1.createCell(1).setCellValue("Phạm Văn Mẫu");
            r1.createCell(3).setCellValue(754);
            r1.createCell(4).setCellValue(617);
            r1.createCell(5).setCellValue(13.5);
            r1.createCell(6).setCellValue(-608);

            // Child parcel of same owner
            var r2 = sheet.createRow(3);
            r2.createCell(2).setCellValue(120);
            r2.createCell(3).setCellValue(1041);
            r2.createCell(4).setCellValue(423);
            r2.createCell(5).setCellValue(423);
            r2.createCell(6).setCellValue(0);
            book.write(out);
        }

        var rows = office.read(file, "theo-chu.xlsx");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).values())
            .containsEntry("fullName", "Phạm Văn Mẫu")
            .containsEntry("mapSheet", "120")
            .containsEntry("parcelNo", "754")
            .containsEntry("areaM2", "13.5");
        assertThat(rows.get(0).values().get("_warnings")).contains("NEGATIVE_AREA");
        assertThat(rows.get(1).values())
            .containsEntry("fullName", "Phạm Văn Mẫu")
            .containsEntry("mapSheet", "120")
            .containsEntry("parcelNo", "1041")
            .containsEntry("areaM2", "423");
    }

    @Test void excludesProjectPortfolioAndSummarySheetsByDefault() throws Exception {
        Path file = directory.resolve("multi-sheets.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var portfolio = book.createSheet("DanhMucDuAn");
            var ph = portfolio.createRow(0);
            ph.createCell(0).setCellValue("STT");
            ph.createCell(1).setCellValue("Tên dự án");
            ph.createCell(2).setCellValue("Địa điểm thực hiện dự án");
            ph.createCell(3).setCellValue("TỔNG QUAN VỀ DỰ ÁN");
            var pr = portfolio.createRow(1);
            pr.createCell(0).setCellValue(1);
            pr.createCell(1).setCellValue("Dự án mẫu tổng hợp");
            pr.createCell(2).setCellValue("Xã Mẫu");

            var summary = book.createSheet("BangTongHop");
            var sh = summary.createRow(0);
            sh.createCell(0).setCellValue("STT");
            sh.createCell(1).setCellValue("Trích đo số");
            sh.createCell(2).setCellValue("Tổng số thửa");
            sh.createCell(3).setCellValue("Tổng số người sử dụng đất");
            sh.createCell(4).setCellValue("Diện tích (m2)");
            var sr = summary.createRow(1);
            sr.createCell(0).setCellValue(1);
            sr.createCell(1).setCellValue("01");
            sr.createCell(2).setCellValue(69);

            var citizens = book.createSheet("ChiTietHoDan");
            var ch = citizens.createRow(0);
            ch.createCell(0).setCellValue("STT");
            ch.createCell(1).setCellValue("Thửa đất số");
            ch.createCell(2).setCellValue("Tờ bản đồ");
            ch.createCell(3).setCellValue("Họ tên chủ sử dụng");
            ch.createCell(4).setCellValue("Diện tích quy hoạch dự án (m2)");
            var cr = citizens.createRow(1);
            cr.createCell(0).setCellValue(1);
            cr.createCell(1).setCellValue("10");
            cr.createCell(2).setCellValue("02");
            cr.createCell(3).setCellValue("Nguyễn Thị Mẫu");
            cr.createCell(4).setCellValue(150);
            book.write(out);
        }

        var inspection = office.inspect(file, "multi-sheets.xlsx", ImportOptions.defaults());
        assertThat(inspection.sheets()).hasSize(3);
        assertThat(inspection.sheets().get(0).detectedProfile()).isEqualTo("PROJECT_PORTFOLIO");
        assertThat(inspection.sheets().get(0).recommendedSelected()).isFalse();
        assertThat(inspection.sheets().get(1).detectedProfile()).isEqualTo("SUMMARY_ONLY");
        assertThat(inspection.sheets().get(1).recommendedSelected()).isFalse();
        assertThat(inspection.sheets().get(2).detectedProfile()).isEqualTo("PARCEL_SURVEY");
        assertThat(inspection.sheets().get(2).recommendedSelected()).isTrue();

        var rows = office.read(file, "multi-sheets.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values()).containsEntry("fullName", "Nguyễn Thị Mẫu");
    }

    @Test void supportsSkipPublicLandSplitCoOwnersCsvAndLegacyXls() throws Exception {
        Path xls = directory.resolve("legacy.xls");
        try (var book = new HSSFWorkbook(); OutputStream out = Files.newOutputStream(xls)) {
            var sheet = book.createSheet("Sheet1");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("STT");
            h.createCell(1).setCellValue("Thửa đất số");
            h.createCell(2).setCellValue("Trích đo số");
            h.createCell(3).setCellValue("Loại đất");
            h.createCell(4).setCellValue("Họ và tên người sử dụng đất");
            h.createCell(5).setCellValue("Tổng diện tích quy hoạch dự án (m2)");
            var r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue(1);
            r1.createCell(1).setCellValue(1);
            r1.createCell(2).setCellValue("01");
            r1.createCell(3).setCellValue("LUC");
            r1.createCell(4).setCellValue("Trần Văn Mẫu+UBND xã");
            r1.createCell(5).setCellValue(71.2);
            var r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue(2);
            r2.createCell(1).setCellValue(3001);
            r2.createCell(2).setCellValue("01");
            r2.createCell(3).setCellValue("DGT");
            r2.createCell(5).setCellValue(2167.6);
            book.write(out);
        }

        ImportOptions skipPublicAndSplit = new ImportOptions(null, true, true, "SKIP", true, true, List.of());
        var xlsRows = office.read(xls, "legacy.xls", skipPublicAndSplit);
        assertThat(xlsRows).hasSize(1);
        assertThat(xlsRows.getFirst().values()).containsEntry("fullName", "Trần Văn Mẫu");

        Path csv = directory.resolve("tcvn3.csv");
        String csvContent = "STT;thöa ®Êt sè;Tê b¶n ®å;Hä tªn chñ sö dông;DiÖn tÝch quy ho¹ch dù ¸n (m2)\n"
            + "1;15;119;Nghiªm V¨n MÉu;24,3\n";
        Files.write(csv, csvContent.getBytes(Charset.forName("windows-1252")));
        var csvRows = office.read(csv, "tcvn3.csv");
        assertThat(csvRows).hasSize(1);
        assertThat(csvRows.getFirst().values())
            .containsEntry("fullName", "Nghiêm Văn Mẫu")
            .containsEntry("parcelNo", "15")
            .containsEntry("mapSheet", "119")
            .containsEntry("areaM2", "24.3");
    }

    @Test void allowsExternalLinksAndMailtoWhileRejectingVba() throws Exception {
        Path file = directory.resolve("external-links.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("DuLieu");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("Họ và tên");
            h.createCell(1).setCellValue("Số thửa");
            h.createCell(2).setCellValue("Tờ bản đồ");
            var r = sheet.createRow(1);
            r.createCell(0).setCellValue("Nguyễn Văn Mẫu");
            r.createCell(1).setCellValue("10");
            r.createCell(2).setCellValue("02");
            book.write(out);
        }
        try (OPCPackage pkg = OPCPackage.open(file.toFile(), PackageAccess.READ_WRITE)) {
            pkg.addExternalRelationship("file:///C:/Temp/MauThamChieu.xlsx",
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/externalLinkPath");
            pkg.addExternalRelationship("mailto:lienhe@example.invalid",
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink");
        }
        Path withExternalZip = appendZipEntry(file, "with-ext-zip.xlsx", "xl/externalLinks/externalLink1.xml",
            "<externalLink xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"/>");
        var rows = office.read(withExternalZip, "with-ext-zip.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values()).containsEntry("fullName", "Nguyễn Văn Mẫu");

        Path withVba = appendZipEntry(file, "macro.xlsx", "xl/vbaProject.bin", "fake-macro");
        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> office.check(withVba, "macro.xlsx"))
            .satisfies(error -> assertThat(error.getStatusCode().value()).isEqualTo(422));
    }

    @Test void detectsExcelFormatByContentWhenExtensionMismatched() throws Exception {
        Path oleAsXlsx = directory.resolve("legacy-named.xlsx");
        try (var book = new HSSFWorkbook(); OutputStream out = Files.newOutputStream(oleAsXlsx)) {
            var sheet = book.createSheet("Sheet1");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("Họ và tên");
            h.createCell(1).setCellValue("Số thửa");
            var r = sheet.createRow(1);
            r.createCell(0).setCellValue("Trần Văn Mẫu");
            r.createCell(1).setCellValue("15");
            book.write(out);
        }
        assertThat(office.read(oleAsXlsx, "legacy-named.xlsx"))
            .singleElement()
            .satisfies(d -> assertThat(d.values()).containsEntry("fullName", "Trần Văn Mẫu"));

        Path ooxmlAsXls = directory.resolve("modern-named.xls");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(ooxmlAsXls)) {
            var sheet = book.createSheet("Sheet1");
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("Họ và tên");
            h.createCell(1).setCellValue("Số thửa");
            var r = sheet.createRow(1);
            r.createCell(0).setCellValue("Lê Thị Mẫu");
            r.createCell(1).setCellValue("16");
            book.write(out);
        }
        assertThat(office.read(ooxmlAsXls, "modern-named.xls"))
            .singleElement()
            .satisfies(d -> assertThat(d.values()).containsEntry("fullName", "Lê Thị Mẫu"));
    }

    @Test void ignoresTrailingEmptyStyledColumnsBeyondMaxColumns() throws Exception {
        Path file = directory.resolve("wide-empty-cols.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("Wide");
            var style = book.createCellStyle();
            var h = sheet.createRow(0);
            h.createCell(0).setCellValue("Họ và tên");
            h.createCell(1).setCellValue("Số thửa");
            h.createCell(2).setCellValue("Tờ bản đồ");
            var r = sheet.createRow(1);
            r.createCell(0).setCellValue("Phạm Văn Mẫu");
            r.createCell(1).setCellValue("22");
            r.createCell(2).setCellValue("03");
            var trailingBlank = r.createCell(80);
            trailingBlank.setCellStyle(style);
            book.write(out);
        }
        var rows = office.read(file, "wide-empty-cols.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values()).containsEntry("fullName", "Phạm Văn Mẫu");
    }

    @Test void extractsTrailingLocalityAndSkipsEmptyTemplateSheets() throws Exception {
        Path file = directory.resolve("dong-tu-multi.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var emptyTpl = book.createSheet("ChuaKy");
            var eh = emptyTpl.createRow(0);
            eh.createCell(0).setCellValue("STT");
            eh.createCell(1).setCellValue("Thửa đất số");
            eh.createCell(2).setCellValue("Họ và tên người sử dụng đất");
            eh.createCell(3).setCellValue("Địa chỉ (thôn)");
            var er = emptyTpl.createRow(1);
            er.createCell(0).setCellValue(1);
            er.createCell(3).setCellValue("Thôn Mẫu");

            var main = book.createSheet("HienTrang");
            var mh = main.createRow(0);
            String[] cols = {"STT", "Thửa đất số", "Trích đo số", "Tổng diện tích (m2)", "Loại đất",
                "Họ và tên người sử dụng đất", "Tổng diện tích quy hoạch dự án (m2)", "Trong đó", "", "Diện tích còn lại (m2)", "Ghi chú"};
            for (int i = 0; i < cols.length; i++) mh.createCell(i).setCellValue(cols[i]);
            var mr = main.createRow(1);
            mr.createCell(0).setCellValue(1);
            mr.createCell(1).setCellValue(48);
            mr.createCell(2).setCellValue("01");
            mr.createCell(3).setCellValue(700);
            mr.createCell(4).setCellValue("LUC");
            mr.createCell(5).setCellValue("Hoàng Văn Mẫu");
            mr.createCell(6).setCellValue(400);
            mr.createCell(9).setCellValue(300);
            mr.createCell(10).setCellValue("Ghi chú giả lập");
            mr.createCell(13).setCellValue("Thôn Mẫu A");
            book.write(out);
        }

        var inspection = office.inspect(file, "dong-tu-multi.xlsx", ImportOptions.defaults());
        assertThat(inspection.sheets()).hasSize(2);
        assertThat(inspection.sheets().get(0).recommendedSelected()).isFalse();
        assertThat(inspection.sheets().get(1).recommendedSelected()).isTrue();

        var rows = office.read(file, "dong-tu-multi.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values())
            .containsEntry("fullName", "Hoàng Văn Mẫu")
            .containsEntry("characteristics", "Ghi chú giả lập")
            .containsEntry("locality", "Thôn Mẫu A");
        assertThat(rows.getFirst().source().get("locality")).isEqualTo("HienTrang!N2");
    }

    @Test void inheritsMultipleCoOwnersAndDecodesMixedTcvn3Tokens() throws Exception {
        Path file = directory.resolve("owner-summary-coowners.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("TheoChu");
            var h = sheet.createRow(0);
            String[] cols = {"STT", "Hä tªn chñ sö dông", "Tê b¶n ®å", "thöa ®Êt sè", "Tæng diÖn tÝch (m2)", "DiÖn tÝch quy ho¹ch dù ¸n (m2)"};
            for (int i = 0; i < cols.length; i++) h.createCell(i).setCellValue(cols[i]);

            var pg = sheet.createRow(1);
            pg.createCell(2).setCellValue(120);
            pg.createCell(3).setCellValue(1063);
            pg.createCell(4).setCellValue(420.2);

            var r1 = sheet.createRow(2);
            r1.createCell(0).setCellValue(109);
            r1.createCell(1).setCellValue("Lª ThÞ Thuý ");
            r1.createCell(4).setCellValue(116);
            r1.createCell(5).setCellValue(116);

            var r2 = sheet.createRow(3);
            r2.createCell(0).setCellValue(110);
            r2.createCell(1).setCellValue("Vò V¨n MÉu (®· chÕt), sö dông Dịu");
            r2.createCell(4).setCellValue(150);
            r2.createCell(5).setCellValue(150);

            var r3 = sheet.createRow(4);
            r3.createCell(0).setCellValue(111);
            r3.createCell(1).setCellValue("NguyÔn V¨n Tóy (chết)");
            r3.createCell(4).setCellValue(154.2);
            r3.createCell(5).setCellValue(154.2);
            book.write(out);
        }

        var rows = office.read(file, "owner-summary-coowners.xlsx");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).values())
            .containsEntry("fullName", "Lê Thị Thuý")
            .containsEntry("parcelNo", "1063")
            .containsEntry("mapSheet", "120");
        assertThat(rows.get(1).values())
            .containsEntry("fullName", "Vũ Văn Mẫu (đã chết), sử dụng Dịu")
            .containsEntry("parcelNo", "1063")
            .containsEntry("mapSheet", "120");
        assertThat(rows.get(2).values())
            .containsEntry("fullName", "Nguyễn Văn Túy (chết)")
            .containsEntry("parcelNo", "1063")
            .containsEntry("mapSheet", "120");
    }

    @Test void inheritsParentChildRowsInAssetInventoryWithoutFalseRowShift() throws Exception {
        Path file = directory.resolve("asset-inventory.xlsx");
        try (var book = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file)) {
            var sheet = book.createSheet("KiemDem");
            sheet.createRow(0).createCell(0).setCellValue("DANH SÁCH KIỂM ĐẾM TÀI SẢN, CÂY CỐI HOA MÀU TRÊN ĐẤT");
            var h = sheet.createRow(1);
            String[] cols = {"STT", "Họ tên chủ sử dụng", "thửa đất số", "Tổng diện tích (m2)", "Diện tích quy hoạch dự án (m2)",
                "Có tài sản cây cối hoa màu trên đất", "Không có tài sản cây cối hoa màu trên đất"};
            for (int i = 0; i < cols.length; i++) h.createCell(i).setCellValue(cols[i]);

            var pg = sheet.createRow(2);
            pg.createCell(2).setCellValue(754);
            pg.createCell(3).setCellValue(617.8);

            var r1 = sheet.createRow(3);
            r1.createCell(0).setCellValue(1);
            r1.createCell(1).setCellValue("Nguyễn Văn Mẫu");
            r1.createCell(3).setCellValue(617);
            r1.createCell(4).setCellValue(13.5);
            r1.createCell(5).setCellValue("x");

            var r2 = sheet.createRow(4);
            r2.createCell(2).setCellValue(1041);
            r2.createCell(3).setCellValue(423);
            r2.createCell(4).setCellValue(423);
            book.write(out);
        }

        var rows = office.read(file, "asset-inventory.xlsx");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).values())
            .containsEntry("fullName", "Nguyễn Văn Mẫu")
            .containsEntry("parcelNo", "754")
            .containsEntry("areaM2", "13.5");
        assertThat(rows.get(0).values().getOrDefault("_warnings", "")).doesNotContain("POSSIBLE_ROW_SHIFT");
        assertThat(rows.get(1).values())
            .containsEntry("fullName", "Nguyễn Văn Mẫu")
            .containsEntry("parcelNo", "1041")
            .containsEntry("areaM2", "423");
    }

    @Test void detectsCommaCsvWhenTitleContainsSemicolon() throws Exception {
        Path csv = directory.resolve("title-semicolon.csv");
        String csvContent = "BẢNG THỐNG KÊ; ĐỢT 1\n"
            + "STT,Họ và tên,Số thửa,Tờ bản đồ,Diện tích (m2)\n"
            + "1,Nguyễn Văn Mẫu,12,01,100.5\n";
        Files.writeString(csv, csvContent, StandardCharsets.UTF_8);

        var rows = office.read(csv, "title-semicolon.csv");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values())
            .containsEntry("fullName", "Nguyễn Văn Mẫu")
            .containsEntry("parcelNo", "12")
            .containsEntry("mapSheet", "01")
            .containsEntry("areaM2", "100.5");
    }

    private Path appendZipEntry(Path source, String targetName, String entryName, String content) throws Exception {
        Path target = directory.resolve(targetName);
        try (var zin = new ZipInputStream(Files.newInputStream(source));
             var zout = new ZipOutputStream(Files.newOutputStream(target))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                zout.putNextEntry(new ZipEntry(entry.getName()));
                zin.transferTo(zout);
                zout.closeEntry();
            }
            zout.putNextEntry(new ZipEntry(entryName));
            zout.write(content.getBytes(StandardCharsets.UTF_8));
            zout.closeEntry();
        }
        return target;
    }
}
