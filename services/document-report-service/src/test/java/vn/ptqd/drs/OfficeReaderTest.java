package vn.ptqd.drs;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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
}
