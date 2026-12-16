package com.mingliang.common.util;

/**
 * 敏感字段脱敏工具。
 *
 * <p>规则：
 * 手机号保留前 3 位与后 4 位（如 138****8000）；
 * 证件号保留前 4 位与后 4 位。
 *
 * <p>null 与长度不足以拆分的短串原样返回，保证脏数据不会让接口抛异常。
 */
public final class MaskUtils {

    /** 脱敏占位符。更新接口可据此识别前端回传的脱敏值，避免把掩码写回数据库。 */
    public static final String MASK = "****";

    private MaskUtils() {
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 8) {
            return phone;
        }
        return phone.substring(0, 3) + MASK + phone.substring(phone.length() - 4);
    }

    public static String maskCertNo(String certNo) {
        if (certNo == null || certNo.length() < 9) {
            return certNo;
        }
        return certNo.substring(0, 4) + MASK + certNo.substring(certNo.length() - 4);
    }

    /** 判断一个值是否为脱敏后的展示值（含掩码占位符）。 */
    public static boolean isMasked(String value) {
        return value != null && value.contains(MASK);
    }
}
