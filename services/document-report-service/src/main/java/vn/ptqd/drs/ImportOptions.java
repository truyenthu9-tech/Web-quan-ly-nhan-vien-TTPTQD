package vn.ptqd.drs;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
record ImportOptions(
    Boolean decodeTcvn3,
    Boolean inheritParentChild,
    Boolean splitCoOwnersPlus,
    String publicLandPolicy,
    Boolean groupMultiParcelOwners,
    Boolean excludeProjectPortfolio,
    Boolean useAi,
    List<SheetConfig> sheets
) {
    ImportOptions(
        Boolean decodeTcvn3,
        Boolean inheritParentChild,
        Boolean splitCoOwnersPlus,
        String publicLandPolicy,
        Boolean groupMultiParcelOwners,
        Boolean excludeProjectPortfolio,
        List<SheetConfig> sheets
    ) {
        this(decodeTcvn3, inheritParentChild, splitCoOwnersPlus, publicLandPolicy, groupMultiParcelOwners, excludeProjectPortfolio, null, sheets);
    }

    static ImportOptions defaults() {
        return new ImportOptions(null, Boolean.TRUE, Boolean.FALSE, "KEEP", Boolean.TRUE, Boolean.TRUE, Boolean.TRUE, List.of());
    }

    /**
     * Safe HTTP default: never sends citizen PII to external AI unless the user explicitly sets useAi=true.
     */
    static ImportOptions httpDefaults() {
        return new ImportOptions(null, Boolean.FALSE, Boolean.FALSE, "KEEP", Boolean.FALSE, Boolean.FALSE, Boolean.FALSE, List.of());
    }

    ImportOptions withDefaultUseAi(boolean fallbackUseAi) {
        return useAi == null ? withUseAi(fallbackUseAi) : this;
    }

    ImportOptions withUseAi(boolean allowed) {
        return new ImportOptions(
            decodeTcvn3,
            inheritParentChild,
            splitCoOwnersPlus,
            publicLandPolicy,
            groupMultiParcelOwners,
            excludeProjectPortfolio,
            allowed,
            sheets == null ? List.of() : sheets
        );
    }

    boolean aiAllowed() {
        return Boolean.TRUE.equals(useAi);
    }

    boolean inheritEnabled() {
        return inheritParentChild == null || inheritParentChild;
    }

    boolean splitCoOwnersEnabled() {
        return Boolean.TRUE.equals(splitCoOwnersPlus);
    }

    String effectivePublicLandPolicy() {
        return "SKIP".equalsIgnoreCase(publicLandPolicy) ? "SKIP" : "KEEP";
    }

    boolean groupOwnersEnabled() {
        return groupMultiParcelOwners == null || groupMultiParcelOwners;
    }

    boolean excludePortfolioEnabled() {
        return excludeProjectPortfolio == null || excludeProjectPortfolio;
    }

    SheetConfig forSheet(int index, String name) {
        if (sheets == null || sheets.isEmpty()) return null;
        for (SheetConfig s : sheets) {
            if (s == null) continue;
            if (s.sheetIndex() != null && s.sheetIndex() == index) return s;
            if (s.sheetName() != null && name != null && s.sheetName().equalsIgnoreCase(name)) return s;
        }
        return null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SheetConfig(
        Integer sheetIndex,
        String sheetName,
        Boolean selected,
        String profile,
        Integer headerRowIndex,
        Integer dataStartRowIndex,
        Boolean decodeTcvn3,
        Map<String, Integer> columnMap
    ) {}
}
