package com.coevolution.migrator;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;

public class XmiReportExporter {

    private final String reportsDir;

    public XmiReportExporter(String reportsDir) {
        this.reportsDir = reportsDir;
        new File(reportsDir).mkdirs();
    }

    public String exportJson(XmiMigrationResult mig,
                             XmiConformanceValidator.ValidationReport val) {
        String ts  = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        File   out = new File(reportsDir, "xmi_report_" + ts + ".json");
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"migration\": {\n");
        sb.append("    \"total\": ").append(mig.total).append(",\n");
        sb.append("    \"success\": ").append(mig.success).append(",\n");
        sb.append("    \"failed\": ").append(mig.failed).append(",\n");
        sb.append("    \"avgDurationMs\": ").append(mig.avgDurationMs).append(",\n");
        sb.append("    \"files\": [\n");
        for (int i = 0; i < mig.fileResults.size(); i++) {
            XmiMigrationResult.FileResult fr = mig.fileResults.get(i);
            sb.append("      { \"input\": \"")
              .append(esc(new File(fr.inputFile).getName()))
              .append("\", \"output\": \"")
              .append(fr.outputFile != null ? esc(new File(fr.outputFile).getName()) : "")
              .append("\", \"success\": ").append(fr.success)
              .append(", \"durationMs\": ").append(fr.durationMs);
            if (fr.errorMessage != null && !fr.errorMessage.isBlank())
                sb.append(", \"error\": \"").append(esc(fr.errorMessage)).append("\"");
            sb.append(" }").append(i < mig.fileResults.size()-1 ? "," : "").append("\n");
        }
        sb.append("    ]\n  },\n");
        sb.append("  \"validation\": { \"total\": ").append(val.total)
          .append(", \"valid\": ").append(val.valid)
          .append(", \"invalid\": ").append(val.invalid).append(" }\n}\n");
        write(out, sb.toString());
        System.out.println("[XMI-EXPORT] JSON: " + out.getAbsolutePath());
        return out.getAbsolutePath();
    }

    public String exportCsv(XmiMigrationResult mig,
                            XmiConformanceValidator.ValidationReport val) {
        String ts  = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        File   out = new File(reportsDir, "xmi_report_" + ts + ".csv");
        StringBuilder sb = new StringBuilder("file,migrationSuccess,durationMs,valid,errors\n");
        for (XmiMigrationResult.FileResult fr : mig.fileResults) {
            String inName  = new File(fr.inputFile).getName();
            String outName = fr.outputFile != null ? new File(fr.outputFile).getName() : "";
            String valid = "", errors = fr.errorMessage == null ? "" : fr.errorMessage;
            for (XmiConformanceValidator.FileValidation fv : val.fileReports) {
                if (fr.success && fv.fileName.equals(outName)) {
                    valid  = String.valueOf(fv.valid);
                    errors = String.join("; ", fv.errors);
                    break;
                }
            }
            sb.append(csv(inName)).append(",").append(fr.success).append(",")
              .append(fr.durationMs).append(",").append(valid).append(",")
              .append(csv(errors)).append("\n");
        }
        write(out, sb.toString());
        System.out.println("[XMI-EXPORT] CSV: " + out.getAbsolutePath());
        return out.getAbsolutePath();
    }

    private void write(File f, String c) {
        try { Files.writeString(f.toPath(), c, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException ex) { throw new java.io.UncheckedIOException("Cannot write " + f, ex); }
    }
    static String esc(String s) {
        return s == null ? "" : new String(com.fasterxml.jackson.core.io.JsonStringEncoder.getInstance().quoteAsString(s));
    }

    static String csv(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\r") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
