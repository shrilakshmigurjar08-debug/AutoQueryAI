package com.fintech.autoquery.service;

import com.fintech.autoquery.model.ActionDtos;
import com.fintech.autoquery.model.ChatDtos;
import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Service
public class DataExportService {

    private static final Logger log = LoggerFactory.getLogger(DataExportService.class);

    /**
     * Generates CSV format with RFC 4180 escaping.
     */
    public byte[] exportToCsv(ActionDtos.ExportRequest request) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);

        List<ChatDtos.ColumnMeta> columns = request.columns();
        // Write CSV Header
        for (int i = 0; i < columns.size(); i++) {
            pw.print(escapeCsv(columns.get(i).name()));
            if (i < columns.size() - 1) pw.print(",");
        }
        pw.println();

        // Write CSV Rows
        for (Map<String, Object> row : request.rows()) {
            for (int i = 0; i < columns.size(); i++) {
                String colName = columns.get(i).name();
                Object val = row.get(colName);
                pw.print(escapeCsv(val != null ? val.toString() : ""));
                if (i < columns.size() - 1) pw.print(",");
            }
            pw.println();
        }

        pw.flush();
        return sw.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Generates styled Institutional Excel (.xlsx) using Apache POI.
     */
    public byte[] exportToExcel(ActionDtos.ExportRequest request) {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            Sheet sheet = workbook.createSheet("Audit Report Data");
            sheet.setDisplayGridlines(true);

            // Title block
            Row titleRow = sheet.createRow(0);
            Cell titleCell = titleRow.createCell(0);
            titleCell.setCellValue("AutoQuery AI // Compliance Grid Export: " + (request.title() != null ? request.title() : "Query Results"));

            XSSFFont titleFont = workbook.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 14);
            titleFont.setColor(new XSSFColor(new byte[]{15, 23, 42}, null)); // Slate 900
            CellStyle titleStyle = workbook.createCellStyle();
            titleStyle.setFont(titleFont);
            titleCell.setCellStyle(titleStyle);

            // SQL metadata row
            Row sqlRow = sheet.createRow(1);
            Cell sqlCell = sqlRow.createCell(0);
            sqlCell.setCellValue("SQL: " + (request.sqlQuery() != null ? request.sqlQuery() : "N/A"));

            // Styles for Header
            XSSFCellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFillForegroundColor(new XSSFColor(new byte[]{15, 23, 42}, null)); // Dark Navy
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            XSSFFont headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerFont.setFontHeightInPoints((short) 10);
            headerStyle.setFont(headerFont);
            headerStyle.setAlignment(HorizontalAlignment.LEFT);
            headerStyle.setVerticalAlignment(VerticalAlignment.CENTER);
            applyCellBorders(headerStyle);

            // Styles for Data Rows
            CellStyle normalStyle = workbook.createCellStyle();
            applyCellBorders(normalStyle);

            CellStyle altStyle = workbook.createCellStyle();
            altStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            applyCellBorders(altStyle);

            DataFormat dataFormat = workbook.createDataFormat();
            CellStyle currencyStyle = workbook.createCellStyle();
            currencyStyle.setDataFormat(dataFormat.getFormat("$#,##0.00"));
            applyCellBorders(currencyStyle);

            // Create Table Header Row
            List<ChatDtos.ColumnMeta> columns = request.columns();
            Row headerRow = sheet.createRow(3);
            headerRow.setHeightInPoints(24);

            for (int colIndex = 0; colIndex < columns.size(); colIndex++) {
                Cell cell = headerRow.createCell(colIndex);
                cell.setCellValue(columns.get(colIndex).name().toUpperCase());
                cell.setCellStyle(headerStyle);
            }

            // Populate Table Data Rows
            int rowIndex = 4;
            for (Map<String, Object> rowData : request.rows()) {
                Row row = sheet.createRow(rowIndex++);
                row.setHeightInPoints(20);

                for (int colIndex = 0; colIndex < columns.size(); colIndex++) {
                    ChatDtos.ColumnMeta colMeta = columns.get(colIndex);
                    Cell cell = row.createCell(colIndex);
                    Object val = rowData.get(colMeta.name());

                    if (val == null) {
                        cell.setCellValue("");
                        cell.setCellStyle(normalStyle);
                    } else if (colMeta.isCurrency() || (colMeta.isNumeric() && val instanceof Number)) {
                        try {
                            cell.setCellValue(new BigDecimal(val.toString()).doubleValue());
                            cell.setCellStyle(currencyStyle);
                        } catch (Exception ex) {
                            cell.setCellValue(val.toString());
                            cell.setCellStyle(normalStyle);
                        }
                    } else {
                        cell.setCellValue(val.toString());
                        cell.setCellStyle(normalStyle);
                    }
                }
            }

            // Auto-size columns with minimum width
            for (int colIndex = 0; colIndex < columns.size(); colIndex++) {
                sheet.autoSizeColumn(colIndex);
                int currentWidth = sheet.getColumnWidth(colIndex);
                if (currentWidth < 3500) {
                    sheet.setColumnWidth(colIndex, 3800);
                }
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (Exception ex) {
            log.error("Excel generation failed: {}", ex.getMessage(), ex);
            throw new RuntimeException("Failed to generate Excel export: " + ex.getMessage());
        }
    }

    /**
     * Generates institutional PDF document with OpenPDF.
     */
    public byte[] exportToPdf(ActionDtos.ExportRequest request) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4.rotate(), 20, 20, 20, 20);
            PdfWriter.getInstance(document, out);
            document.open();

            // Header Banner
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, new Color(15, 23, 42));
            Paragraph header = new Paragraph("AutoQuery AI // Compliance Regulatory Investigation Dossier", headerFont);
            header.setSpacingAfter(4);
            document.add(header);

            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
            Paragraph meta = new Paragraph("Generated: " + DateTimeFormatter.ISO_INSTANT.format(Instant.now()) + " | SOC-2 / FINRA Compliant", subFont);
            meta.setSpacingAfter(12);
            document.add(meta);

            // Table
            List<ChatDtos.ColumnMeta> columns = request.columns();
            PdfPTable table = new PdfPTable(columns.size());
            table.setWidthPercentage(100);

            // Table Headers
            Font thFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);
            for (ChatDtos.ColumnMeta col : columns) {
                PdfPCell th = new PdfPCell(new Phrase(col.name(), thFont));
                th.setBackgroundColor(new Color(15, 23, 42));
                th.setPadding(6);
                table.addCell(th);
            }

            // Table Data
            Font tdFont = FontFactory.getFont(FontFactory.HELVETICA, 8, new Color(30, 41, 59));
            for (Map<String, Object> row : request.rows()) {
                for (ChatDtos.ColumnMeta col : columns) {
                    Object val = row.get(col.name());
                    PdfPCell td = new PdfPCell(new Phrase(val != null ? val.toString() : "-", tdFont));
                    td.setPadding(4);
                    table.addCell(td);
                }
            }

            document.add(table);
            document.close();
            return out.toByteArray();
        } catch (Exception ex) {
            log.error("PDF generation failed: {}", ex.getMessage(), ex);
            throw new RuntimeException("Failed to generate PDF: " + ex.getMessage());
        }
    }

    private void applyCellBorders(CellStyle style) {
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
