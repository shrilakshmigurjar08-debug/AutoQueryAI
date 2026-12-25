package com.fintech.autoquery.controller;

import com.fintech.autoquery.model.ActionDtos;
import com.fintech.autoquery.service.DataExportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/export")
public class ExportController {

    private final DataExportService exportService;

    public ExportController(DataExportService exportService) {
        this.exportService = exportService;
    }

    @PostMapping("/csv")
    public ResponseEntity<byte[]> exportCsv(@RequestBody ActionDtos.ExportRequest request) {
        byte[] csvData = exportService.exportToCsv(request);
        String filename = "compliance_export_" + Instant.now().getEpochSecond() + ".csv";

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csvData);
    }

    @PostMapping("/excel")
    public ResponseEntity<byte[]> exportExcel(@RequestBody ActionDtos.ExportRequest request) {
        byte[] excelData = exportService.exportToExcel(request);
        String filename = "compliance_audit_grid_" + Instant.now().getEpochSecond() + ".xlsx";

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(excelData);
    }

    @PostMapping("/pdf")
    public ResponseEntity<byte[]> exportPdf(@RequestBody ActionDtos.ExportRequest request) {
        byte[] pdfData = exportService.exportToPdf(request);
        String filename = "compliance_dossier_" + Instant.now().getEpochSecond() + ".pdf";

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdfData);
    }
}
