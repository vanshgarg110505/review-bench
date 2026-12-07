package com.acme.reports;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class CsvExporter {
    public void export(List<Row> rows, Path target) throws IOException {
        BufferedWriter writer = Files.newBufferedWriter(target);
        writer.write("id,name,total");
        writer.newLine();
        for (Row r : rows) {
            writer.write(r.id() + "," + r.name() + "," + r.total());
            writer.newLine();
        }
        writer.close();
    }

    public record Row(long id, String name, double total) {}
}
