package vn.ptqd.drs;

import org.apache.poi.openxml4j.opc.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.*;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.text.Normalizer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import static vn.ptqd.drs.Remote.error;

@Component
class OfficeReader implements DocumentExtractor {
    private static final int MAX_ROWS=5000, MAX_COLUMNS=64;
    private static final String HYPERLINK_RELATIONSHIP = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink";
    private static final Pattern PARCEL_AND_SHEET = Pattern.compile("(?iu)^\\s*thửa\\s+(.+?)\\s*,\\s*tờ(?:\\s+bản\\s+đồ)?\\s+(\\S+)\\s*$");
    private static final Pattern AREA = Pattern.compile("(?iu)^\\s*(\\d+(?:\\.\\d{3})*(?:,\\d+)?|\\d+(?:\\.\\d+)?)(?:\\s*m[²2])?(?:\\s*\\(.*\\))?\\s*$");
    private static final Pattern TDP_SUFFIX = Pattern.compile("(?iu)\\((TDP\\s+[^)]+)\\)\\s*$");
    private static final Map<String,String> HEADERS=Map.ofEntries(
        Map.entry("identitykey","identityKey"),Map.entry("mã định danh nội bộ","identityKey"),
        Map.entry("mã người dân","identityKey"),Map.entry("mã hồ sơ","identityKey"),
        Map.entry("fullname","fullName"),Map.entry("họ tên","fullName"),
        Map.entry("họ và tên","fullName"),Map.entry("họ tên chủ sử dụng đất","fullName"),Map.entry("address","address"),Map.entry("địa chỉ","address"),
        Map.entry("parcelno","parcelNo"),Map.entry("số thửa","parcelNo"),Map.entry("số thửa đất","parcelNo"),
        Map.entry("mapsheet","mapSheet"),Map.entry("số tờ bản đồ","mapSheet"),Map.entry("số tờ","mapSheet"),
        Map.entry("locality","locality"),Map.entry("địa bàn","locality"),Map.entry("aream2","areaM2"),
        Map.entry("diện tích (m²)","areaM2"),Map.entry("diện tích (m2)","areaM2"),Map.entry("diện tích dự kiến thu hồi","areaM2"),Map.entry("landuse","landUse"),
        Map.entry("mục đích sử dụng","landUse"),Map.entry("crops","crops"),Map.entry("hoa màu","crops"),
        Map.entry("characteristics","characteristics"),Map.entry("đặc điểm","characteristics"),
        Map.entry("văn bản / nguồn công khai","characteristics"),Map.entry("nguồn công khai","characteristics"),Map.entry("văn bản","characteristics"),
        Map.entry("dự án thực hiện","projectName"),Map.entry("projectname","projectName"),
        Map.entry("trạng thái xử lý","processingStatus"),Map.entry("trạng thái","processingStatus"),Map.entry("processingstatus","processingStatus"),
        Map.entry("assignedemployee","assignedEmployee"),Map.entry("assignee","assignedEmployee"),
        Map.entry("nhân viên phụ trách","assignedEmployee"),Map.entry("người phụ trách","assignedEmployee"),
        Map.entry("phụ trách","assignedEmployee"));

    @Override public void check(Path file,String name)throws IOException {
        String ext=name.toLowerCase(Locale.ROOT);
        if(!(ext.endsWith(".xlsx") || ext.endsWith(".docx"))) throw error(415,"Cần tệp DOCX hoặc XLSX");
        String required=ext.endsWith(".xlsx")?"xl/workbook.xml":"word/document.xml";
        try(var zip=new ZipFile(file.toFile())) {
            if(zip.getEntry(required)==null || zip.getEntry("[Content_Types].xml")==null) throw error(415,"Loại tệp không khớp nội dung");
            if(zip.size()>2000) throw error(422,"Cấu trúc tệp vượt giới hạn");
            long total=0;
            for(var entry:Collections.list(zip.entries())) {
                String part=entry.getName().toLowerCase(Locale.ROOT);
                long size=entry.getSize(); total+=size;
                if(size<0 || total>32L*1024*1024 || part.contains("vbaproject") || part.contains("/embeddings/") || part.contains("externallinks/"))
                    throw error(422,"Tệp có nội dung ngoài phạm vi cho phép");
            }
        } catch(ZipException ex) {throw error(415,"Tệp Office không hợp lệ");}
        try(var pkg=OPCPackage.open(file.toFile(),PackageAccess.READ)) {
            for(var rel:pkg.getRelationships()) rejectExternal(rel);
            for(var part:pkg.getParts()) {
                if(part.getContentType().toLowerCase(Locale.ROOT).contains("macroenabled")) throw error(422,"Tệp chứa macro");
                if(!part.isRelationshipPart()) for(var rel:part.getRelationships()) rejectExternal(rel);
            }
        } catch(org.apache.poi.openxml4j.exceptions.InvalidFormatException ex) {throw error(415,"Gói Office không hợp lệ");}
    }
    private void rejectExternal(PackageRelationship r) {
        if(r.getTargetMode()!=TargetMode.EXTERNAL) return;
        String target=r.getTargetURI().toString().toLowerCase(Locale.ROOT);
        if(HYPERLINK_RELATIONSHIP.equals(r.getRelationshipType()) &&
            (target.startsWith("https://") || target.startsWith("http://"))) return;
        throw error(422,"Tệp có liên kết ngoài không được hỗ trợ");
    }
    @Override public List<Draft> read(Path file,String originalName)throws IOException {
        check(file,originalName);
        List<Draft> rows=new ArrayList<>();
        if(originalName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            try(var stream=Files.newInputStream(file);var wb=new XSSFWorkbook(stream)){
                var fmt=new DataFormatter(Locale.ROOT);
                for(var sh:wb){
                    List<String> headers=null;
                    for(var row:sh){
                        int count=row.getLastCellNum();
                        if(count>MAX_COLUMNS) throw error(422,"Quá nhiều cột");
                        List<String> values=new ArrayList<>(),loc=new ArrayList<>();
                        for(int i=0;i<count;i++){
                            Cell c=row.getCell(i);
                            values.add(c==null?"":fmt.formatCellValue(c));
                            loc.add(sh.getSheetName()+"!"+new org.apache.poi.ss.util.CellReference(row.getRowNum(),i).formatAsString());
                        }
                        if(values.stream().allMatch(String::isBlank))continue;
                        if(headers==null){headers=values;continue;}
                        add(rows,headers,values,loc);
                    }
                }
            }
        } else try(var stream=Files.newInputStream(file);var doc=new XWPFDocument(stream)){
            int tableNo=0;
            for(var tbl:doc.getTables()){
                tableNo++; List<String> headers=null; int rowNo=0;
                for(var row:tbl.getRows()){
                    rowNo++; List<String> vals=new ArrayList<>(),loc=new ArrayList<>();
                    if(row.getTableCells().size()>MAX_COLUMNS)throw error(422,"Quá nhiều cột");
                    for(var cell:row.getTableCells()){
                        vals.add(cell.getText()); loc.add("table/"+tableNo+"/row/"+rowNo+"/cell/"+vals.size());
                    }
                    if(vals.stream().allMatch(String::isBlank))continue;
                    if(headers==null){headers=vals;continue;}
                    add(rows,headers,vals,loc);
                }
            }
            if(rows.isEmpty()){
                int n=0;
                for(var paragraph:doc.getParagraphs()){
                    n++;
                    if(!paragraph.getText().isBlank())add(rows,List.of("text"),List.of(paragraph.getText()),List.of("paragraph/"+n));
                }
            }
        }
        if(rows.isEmpty())throw error(422,"Không tìm thấy dòng có dữ liệu");
        return rows;
    }
    private void add(List<Draft> rows,List<String> headers,List<String> values,List<String> loc){
        if(rows.size()>=MAX_ROWS)throw error(422,"Quá nhiều dòng");
        Map<String,String> raw=new LinkedHashMap<>(),src=new LinkedHashMap<>(),draft=new LinkedHashMap<>();
        var normalized=headers.stream().map(header->HEADERS.get(
            Normalizer.normalize(header.strip(),Normalizer.Form.NFC).toLowerCase(Locale.ROOT))).toList();
        var counts=normalized.stream().filter(Objects::nonNull).collect(Collectors.groupingBy(Function.identity(),Collectors.counting()));
        for(int i=0;i<values.size();i++){
            if(values.get(i).length()>8192)throw error(422,"Ô dữ liệu quá dài");
            String h=i<headers.size()?headers.get(i).strip():"";
            String field=i<normalized.size()?normalized.get(i):null;
            String k="column"+(i+1);
            raw.put(k,values.get(i));raw.put(k+"Header",h);src.put(k,loc.get(i));
            if(field!=null && counts.get(field)==1 && !values.get(i).isBlank()){
                String value=values.get(i).strip();
                if("areaM2".equals(field)) {
                    var area=AREA.matcher(value);
                    if(!area.matches()) continue;
                    String num=area.group(1);
                    value=num.contains(",")?num.replace(".","").replace(',','.'):num.matches("\\d{1,3}(\\.\\d{3})+")?num.replace(".",""):num;
                }
                draft.put(field,value);src.put(field,loc.get(i));
            } else if("số thửa / tờ bản đồ".equals(Normalizer.normalize(h,Normalizer.Form.NFC).toLowerCase(Locale.ROOT))) {
                var parcel=PARCEL_AND_SHEET.matcher(values.get(i));
                if(parcel.matches()) {
                    draft.put("parcelNo",parcel.group(1).strip());
                    draft.put("mapSheet",parcel.group(2).strip());
                    src.put("parcelNo",loc.get(i));
                    src.put("mapSheet",loc.get(i));
                }
            }
        }
        if(!draft.containsKey("address") && draft.containsKey("fullName")) {
            var m=TDP_SUFFIX.matcher(draft.get("fullName"));
            if(m.find()) {
                draft.put("address",m.group(1).strip());
                src.put("address",src.get("fullName"));
            }
        }
        rows.add(new Draft(src,raw,draft));
    }
}
