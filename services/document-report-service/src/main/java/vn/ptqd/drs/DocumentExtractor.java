package vn.ptqd.drs;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

interface DocumentExtractor {
    record Draft(Map<String, String> source, Map<String, String> raw, Map<String, String> values) {}

    void check(Path file, String name) throws IOException;

    default List<Draft> read(Path file, String name) throws IOException {
        return read(file, name, ImportOptions.defaults());
    }

    List<Draft> read(Path file, String name, ImportOptions options) throws IOException;

    ImportInspection inspect(Path file, String name, ImportOptions options) throws IOException;
}
