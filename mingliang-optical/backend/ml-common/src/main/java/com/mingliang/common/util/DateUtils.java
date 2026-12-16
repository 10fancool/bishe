package com.mingliang.common.util;

import com.mingliang.common.exception.BizException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/**
 * 查询参数里的日期解析。
 * 前端把日期当字符串传，格式不对属于参数错误，必须返回 400 而不是让
 * DateTimeParseException 落到全局 500。
 */
public final class DateUtils {

    private DateUtils() {
    }

    public static LocalDate parseDate(String text, String field) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new BizException(400, field + "格式不正确，应为 yyyy-MM-dd");
        }
    }
}
