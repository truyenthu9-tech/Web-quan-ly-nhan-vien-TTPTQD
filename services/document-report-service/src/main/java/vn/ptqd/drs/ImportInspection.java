package vn.ptqd.drs;

import java.util.List;
import java.util.Map;

record ImportInspection(
    String fileName,
    String fileType,
    boolean aiAvailable,
    boolean aiUsed,
    List<SheetReport> sheets
) {
    ImportInspection(String fileName, String fileType, List<SheetReport> sheets) {
        this(fileName, fileType, false, false, sheets);
    }

    record SheetReport(
        int sheetIndex,
        String sheetName,
        String detectedProfile,
        String profileLabel,
        boolean recommendedSelected,
        boolean tcvn3Detected,
        int headerRowIndex,
        int headerRowsCount,
        int dataStartRowIndex,
        List<ColumnInfo> columns,
        Map<String, Integer> mapping,
        List<PreviewRow> previewRows,
        SheetStats stats,
        List<String> sheetWarnings
    ) {}

    record ColumnInfo(
        int colIndex,
        String colLetter,
        String label,
        String mappedField
    ) {}

    record PreviewRow(
        int rowNumber,
        Map<String, String> values,
        List<String> warnings,
        boolean publicLand,
        boolean inherited
    ) {}

    record SheetStats(
        int totalCandidateRows,
        int coOwnedRows,
        int publicLandRows,
        int warningCount,
        int negativeAreaCount
    ) {}
}
