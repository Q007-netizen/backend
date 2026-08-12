package com.filemate.server.support.document;

import org.apache.poi.hslf.usermodel.HSLFSlide;
import org.apache.poi.hslf.usermodel.HSLFSlideShow;
import org.apache.poi.hslf.usermodel.HSLFTextBox;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class OfficeDocumentParserTest {

    private final OfficeDocumentParser parser = new OfficeDocumentParser();

    @Test
    void extractsXlsxWithSheetAndRowMarkers() throws Exception {
        byte[] content = createWorkbook(new XSSFWorkbook());

        OfficeDocumentParser.OfficeParseResult result = parser.parse(
                content,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                10_000
        ).orElseThrow();

        assertTrue(result.text().contains("[Sheet: 销售数据]"));
        assertTrue(result.text().contains("Row 1: 产品\t数量"));
        assertTrue(result.text().contains("Row 2: 文件柜\t12"));
        assertFalse(result.truncated());
    }

    @Test
    void extractsLegacyXlsWithTheSameStructure() throws Exception {
        byte[] content = createWorkbook(new HSSFWorkbook());

        OfficeDocumentParser.OfficeParseResult result = parser.parse(
                content,
                "application/vnd.ms-excel",
                10_000
        ).orElseThrow();

        assertTrue(result.text().contains("[Sheet: 销售数据]"));
        assertTrue(result.text().contains("Row 2: 文件柜\t12"));
    }

    @Test
    void extractsPptxWithSlideMarkers() throws Exception {
        byte[] content;
        try (XMLSlideShow slideShow = new XMLSlideShow();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            addPptxSlide(slideShow, "第一页标题");
            addPptxSlide(slideShow, "第二页内容");
            slideShow.write(output);
            content = output.toByteArray();
        }

        OfficeDocumentParser.OfficeParseResult result = parser.parse(
                content,
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                10_000
        ).orElseThrow();

        assertTrue(result.text().contains("[Slide: 1]"));
        assertTrue(result.text().contains("第一页标题"));
        assertTrue(result.text().contains("[Slide: 2]"));
        assertTrue(result.text().contains("第二页内容"));
    }

    @Test
    void extractsLegacyPptWithSlideMarkers() throws Exception {
        byte[] content;
        try (HSLFSlideShow slideShow = new HSLFSlideShow();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            HSLFSlide first = slideShow.createSlide();
            HSLFTextBox firstText = new HSLFTextBox();
            firstText.setText("旧版第一页");
            first.addShape(firstText);

            HSLFSlide second = slideShow.createSlide();
            HSLFTextBox secondText = new HSLFTextBox();
            secondText.setText("旧版第二页");
            second.addShape(secondText);

            slideShow.write(output);
            content = output.toByteArray();
        }

        OfficeDocumentParser.OfficeParseResult result = parser.parse(
                content,
                "application/vnd.ms-powerpoint",
                10_000
        ).orElseThrow();

        assertTrue(result.text().contains("[Slide: 1]"));
        assertTrue(result.text().contains("旧版第一页"));
        assertTrue(result.text().contains("[Slide: 2]"));
        assertTrue(result.text().contains("旧版第二页"));
    }

    @Test
    void returnsEmptyForFormatsHandledByTika() throws Exception {
        Optional<OfficeDocumentParser.OfficeParseResult> result = parser.parse(
                "plain text".getBytes(),
                "txt/plain",
                10_000
        );

        assertTrue(result.isEmpty());
    }

    @Test
    void truncatesDuringExtractionInsteadOfAfterBuildingFullText() throws Exception {
        byte[] content = createWorkbook(new XSSFWorkbook());

        OfficeDocumentParser.OfficeParseResult result = parser.parse(
                content,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                20
        ).orElseThrow();

        assertEquals(20, result.text().length());
        assertTrue(result.truncated());
    }

    private static byte[] createWorkbook(Workbook workbook) throws Exception {
        try (workbook; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("销售数据");
            sheet.createRow(0).createCell(0).setCellValue("产品");
            sheet.getRow(0).createCell(1).setCellValue("数量");
            sheet.createRow(1).createCell(0).setCellValue("文件柜");
            sheet.getRow(1).createCell(1).setCellValue(12);
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private static void addPptxSlide(XMLSlideShow slideShow, String text) {
        XSLFSlide slide = slideShow.createSlide();
        XSLFTextBox textBox = slide.createTextBox();
        textBox.setText(text);
    }
}
