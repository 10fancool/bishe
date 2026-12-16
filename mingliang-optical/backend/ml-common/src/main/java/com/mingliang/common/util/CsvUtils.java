package com.mingliang.common.util;

import jakarta.servlet.http.HttpServletResponse;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 轻量 CSV 导出：UTF-8 BOM + 标准转义，避免 Excel 打开中文乱码。
 */
public final class CsvUtils {

    private CsvUtils() {
    }

    public static void write(HttpServletResponse response, String filename,
                             List<String> headers, List<List<String>> rows) {
        response.setContentType("text/csv;charset=UTF-8");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", "attachment;filename=\"" + filename + "\"");
        try (PrintWriter writer = response.getWriter()) {
            writer.write('﻿');
            writeRow(writer, headers);
            for (List<String> row : rows) {
                writeRow(writer, row);
            }
            writer.flush();
        } catch (Exception e) {
            throw new IllegalStateException("导出 CSV 失败", e);
        }
    }

    private static void writeRow(PrintWriter writer, List<String> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                writer.write(',');
            }
            writer.write(escape(values.get(i)));
        }
        writer.write("\r\n");
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        boolean needQuote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        if (!needQuote) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
