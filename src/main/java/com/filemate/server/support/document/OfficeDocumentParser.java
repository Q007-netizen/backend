package com.filemate.server.support.document;

import org.apache.poi.hslf.usermodel.HSLFShape;
import org.apache.poi.hslf.usermodel.HSLFSlide;
import org.apache.poi.hslf.usermodel.HSLFSlideShow;
import org.apache.poi.hslf.usermodel.HSLFTable;
import org.apache.poi.hslf.usermodel.HSLFTextShape;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Optional;

/**
 * 使用 Apache POI 保留 Office 文档中的工作表、行和幻灯片边界。
 *
 * <p>Tika 负责通用格式识别与降级提取；这里只处理需要结构化标记的 Excel 和
 * PowerPoint，避免 Agent 收到一段无法判断来源位置的平铺文本。</p>
 */
@Component
public class OfficeDocumentParser {

    private static final String XLS_MIME = "application/vnd.ms-excel";
    private static final String XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String PPT_MIME = "application/vnd.ms-powerpoint";
    private static final String PPTX_MIME =
            "application/vnd.openxmlformats-officedocument.presentationml.presentation";

    public Optional<OfficeParseResult> parse(byte[] content,
                                             String detectedMimeType,
                                             int maxCharacters) throws IOException {
        if (XLS_MIME.equalsIgnoreCase(detectedMimeType)
                || XLSX_MIME.equalsIgnoreCase(detectedMimeType)) {
            return Optional.of(parseWorkbook(content, maxCharacters));
        }
        if (PPTX_MIME.equalsIgnoreCase(detectedMimeType)) {
            return Optional.of(parsePowerPoint(content, maxCharacters));
        }
        if (PPT_MIME.equalsIgnoreCase(detectedMimeType)) {
            return Optional.of(parseLegacyPowerPoint(content, maxCharacters));
        }
        return Optional.empty();
    }

    private OfficeParseResult parseWorkbook(byte[] content,
                                            int maxCharacters) throws IOException {
        LimitedTextBuilder output = new LimitedTextBuilder(maxCharacters);
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();

            for (int sheetIndex = 0;
                 sheetIndex < workbook.getNumberOfSheets() && output.canContinue();
                 sheetIndex++) {
                Sheet sheet = workbook.getSheetAt(sheetIndex);
                output.appendLine("[Sheet: " + sheet.getSheetName() + "]");

                for (Row row : sheet) {
                    if (!output.canContinue()) {
                        break;
                    }
                    appendWorkbookRow(output, row, formatter, evaluator);
                }
                output.appendLine("");
            }
        }
        return output.result();
    }

    private void appendWorkbookRow(LimitedTextBuilder output,
                                   Row row,
                                   DataFormatter formatter,
                                   FormulaEvaluator evaluator) {
        int firstCell = Math.max(0, row.getFirstCellNum());
        int lastCell = row.getLastCellNum();
        if (lastCell <= firstCell) {
            return;
        }

        StringBuilder rowText = new StringBuilder("Row ")
                .append(row.getRowNum() + 1)
                .append(": ");
        boolean containsText = false;
        for (int column = firstCell; column < lastCell; column++) {
            if (column > firstCell) {
                rowText.append('\t');
            }
            Cell cell = row.getCell(column, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
            if (cell == null) {
                continue;
            }

            String value;
            try {
                value = formatter.formatCellValue(cell, evaluator);
            } catch (RuntimeException ignored) {
                // 外部公式引用可能无法求值，仍保留单元格当前缓存值。
                value = formatter.formatCellValue(cell);
            }
            rowText.append(value);
            containsText |= !value.isBlank();
        }
        if (containsText) {
            output.appendLine(rowText.toString());
        }
    }

    private OfficeParseResult parsePowerPoint(byte[] content,
                                              int maxCharacters) throws IOException {
        LimitedTextBuilder output = new LimitedTextBuilder(maxCharacters);
        try (XMLSlideShow slideShow = new XMLSlideShow(new ByteArrayInputStream(content))) {
            int slideNumber = 1;
            for (XSLFSlide slide : slideShow.getSlides()) {
                if (!output.canContinue()) {
                    break;
                }
                output.appendLine("[Slide: " + slideNumber++ + "]");
                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTable table) {
                        appendModernTable(output, table);
                    } else if (shape instanceof XSLFTextShape textShape) {
                        output.appendBlock(textShape.getText());
                    }
                    if (!output.canContinue()) {
                        break;
                    }
                }
                output.appendLine("");
            }
        }
        return output.result();
    }

    private void appendModernTable(LimitedTextBuilder output, XSLFTable table) {
        for (int row = 0; row < table.getNumberOfRows() && output.canContinue(); row++) {
            StringBuilder rowText = new StringBuilder();
            for (int column = 0; column < table.getNumberOfColumns(); column++) {
                if (column > 0) {
                    rowText.append('\t');
                }
                if (table.getCell(row, column) != null) {
                    rowText.append(table.getCell(row, column).getText());
                }
            }
            output.appendLine(rowText.toString());
        }
    }

    private OfficeParseResult parseLegacyPowerPoint(byte[] content,
                                                    int maxCharacters) throws IOException {
        LimitedTextBuilder output = new LimitedTextBuilder(maxCharacters);
        try (HSLFSlideShow slideShow = new HSLFSlideShow(new ByteArrayInputStream(content))) {
            int slideNumber = 1;
            for (HSLFSlide slide : slideShow.getSlides()) {
                if (!output.canContinue()) {
                    break;
                }
                output.appendLine("[Slide: " + slideNumber++ + "]");
                for (HSLFShape shape : slide.getShapes()) {
                    if (shape instanceof HSLFTable table) {
                        appendLegacyTable(output, table);
                    } else if (shape instanceof HSLFTextShape textShape) {
                        output.appendBlock(textShape.getText());
                    }
                    if (!output.canContinue()) {
                        break;
                    }
                }
                output.appendLine("");
            }
        }
        return output.result();
    }

    private void appendLegacyTable(LimitedTextBuilder output, HSLFTable table) {
        for (int row = 0; row < table.getNumberOfRows() && output.canContinue(); row++) {
            StringBuilder rowText = new StringBuilder();
            for (int column = 0; column < table.getNumberOfColumns(); column++) {
                if (column > 0) {
                    rowText.append('\t');
                }
                if (table.getCell(row, column) != null) {
                    rowText.append(table.getCell(row, column).getText());
                }
            }
            output.appendLine(rowText.toString());
        }
    }

    public record OfficeParseResult(String text, boolean truncated) {
    }

    /**
     * 在构建结构化文本时执行硬上限，避免 POI 先生成超大字符串后才截断。
     */
    private static final class LimitedTextBuilder {

        private final StringBuilder text = new StringBuilder();
        private final int maxCharacters;
        private boolean truncated;

        private LimitedTextBuilder(int maxCharacters) {
            if (maxCharacters <= 0) {
                throw new IllegalArgumentException("maxCharacters must be positive");
            }
            this.maxCharacters = maxCharacters;
        }

        private boolean canContinue() {
            return text.length() < maxCharacters;
        }

        private void appendLine(String value) {
            append(value);
            append("\n");
        }

        private void appendBlock(String value) {
            if (value == null || value.isBlank()) {
                return;
            }
            appendLine(value.trim());
        }

        private void append(String value) {
            if (value == null || value.isEmpty()) {
                return;
            }
            int remaining = maxCharacters - text.length();
            if (remaining <= 0) {
                truncated = true;
                return;
            }
            if (value.length() <= remaining) {
                text.append(value);
                return;
            }

            int safeLength = remaining;
            if (safeLength > 0 && safeLength < value.length()
                    && Character.isHighSurrogate(value.charAt(safeLength - 1))
                    && Character.isLowSurrogate(value.charAt(safeLength))) {
                safeLength--;
            }
            text.append(value, 0, safeLength);
            truncated = true;
        }

        private OfficeParseResult result() {
            return new OfficeParseResult(text.toString().trim(), truncated);
        }
    }
}
